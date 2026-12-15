/*
 * Copyright 2025 Crown Copyright
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package stroom.pathways.impl;

import stroom.bytebuffer.impl6.ByteBuffers;
import stroom.cluster.lock.api.ClusterLockService;
import stroom.docref.DocRef;
import stroom.docstore.api.DocumentNotFoundException;
import stroom.pathways.shared.ChangeRowPage;
import stroom.pathways.shared.ChangeSetPage;
import stroom.pathways.shared.DeletePathway;
import stroom.pathways.shared.EditConstraint;
import stroom.pathways.shared.EditLocks;
import stroom.pathways.shared.FetchConstraintsRequest;
import stroom.pathways.shared.FetchPathwayRequest;
import stroom.pathways.shared.FindChangeRowsRequest;
import stroom.pathways.shared.FindChangeSetsRequest;
import stroom.pathways.shared.FindPathwayCriteria;
import stroom.pathways.shared.FindPathwayViolationCriteria;
import stroom.pathways.shared.PathwayAsAt;
import stroom.pathways.shared.PathwayResultPage;
import stroom.pathways.shared.PathwayViolationResultPage;
import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.RemoveConstraints;
import stroom.pathways.shared.RemoveNode;
import stroom.pathways.shared.RollbackNode;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.AbstractRange;
import stroom.pathways.shared.pathway.AbstractSet;
import stroom.pathways.shared.pathway.AbstractValue;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.ConstraintValue;
import stroom.pathways.shared.pathway.MutationCounts;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.NanoTimeRange;
import stroom.pathways.shared.pathway.NodeChange;
import stroom.pathways.shared.pathway.NodeUsage;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathStep;
import stroom.pathways.shared.pathway.PathUse;
import stroom.pathways.shared.pathway.Paths;
import stroom.pathways.shared.pathway.Pathway;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.pathways.shared.pathway.PathwayReplay;
import stroom.pathways.shared.pathway.PathwayUsage;
import stroom.pathways.shared.pathway.Regex;
import stroom.planb.impl.dao.LmdbWriter;
import stroom.planb.impl.dao.ShardKeyRouter;
import stroom.planb.impl.dao.trace.NanoTimeUtil;
import stroom.planb.impl.dao.trace.PathwaysDb;
import stroom.planb.shared.SharedFileStoreSettings;
import stroom.security.api.SecurityContext;
import stroom.security.shared.DocumentPermission;
import stroom.util.exception.ThrowingConsumer;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;
import stroom.util.shared.EntityServiceException;
import stroom.util.shared.NullSafe;
import stroom.util.shared.PermissionException;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.PatternSyntaxException;

@Singleton
public class PathwaysService {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(PathwaysService.class);

    private final PathwaysStore pathwaysStore;
    private final ShardedPathwayReader shardedPathwayReader;
    private final PathwaysShardStore shardStore;
    private final ClusterLockService clusterLockService;
    private final ByteBuffers byteBuffers;
    private final MutationLog mutationLog;
    private final ViolationLog violationLog;
    private final PathwaySerde pathwaySerde;
    private final SecurityContext securityContext;

    @Inject
    public PathwaysService(final ShardedPathwayReader shardedPathwayReader,
                           final PathwaysStore pathwaysStore,
                           final PathwaysShardStore shardStore,
                           final ClusterLockService clusterLockService,
                           final ByteBuffers byteBuffers,
                           final MutationLog mutationLog,
                           final ViolationLog violationLog,
                           final PathwaySerde pathwaySerde,
                           final SecurityContext securityContext) {
        this.shardedPathwayReader = shardedPathwayReader;
        this.pathwaysStore = pathwaysStore;
        this.shardStore = shardStore;
        this.clusterLockService = clusterLockService;
        this.byteBuffers = byteBuffers;
        this.mutationLog = mutationLog;
        this.violationLog = violationLog;
        this.pathwaySerde = pathwaySerde;
        this.securityContext = securityContext;
    }

    public PathwayResultPage findPathways(final FindPathwayCriteria criteria) {
        // The model lives on the shared file store, split by operation name, so any node can answer
        // from it. Nothing has to work out which node holds it, and nothing has to be asked.
        return shardedPathwayReader.findPathways(doc(criteria.getDataSourceRef()), criteria);
    }

    public ChangeSetPage findChangeSets(final FindChangeSetsRequest request) {
        return shardedPathwayReader.findChangeSets(doc(request.getPathwaysDocRef()), request);
    }

    public ChangeRowPage findChangeRows(final FindChangeRowsRequest request) {
        return shardedPathwayReader.findChangeRows(doc(request.getPathwaysDocRef()), request);
    }

    private PathwaysDoc doc(final DocRef docRef) {
        final PathwaysDoc pathwaysDoc = pathwaysStore.readDocument(docRef);
        if (pathwaysDoc == null) {
            throw new DocumentNotFoundException(docRef);
        }
        return pathwaysDoc;
    }

    public PathwayViolationResultPage findViolations(final FindPathwayViolationCriteria criteria) {
        return shardedPathwayReader.findViolations(doc(criteria.getPathwaysDocRef()), criteria);
    }

    /**
     * One learnt pathway as it stood at a moment, for the drawing, with its nodes outlined: no path,
     * no constraints and no change figures. {@link #fetchConstraints} gives one node's constraints.
     *
     * @param request the pathway and the moment it is wanted as.
     * @return the outlined pathway, or null where the document holds no pathway of that name.
     */
    public PathwayAsAt fetchPathway(final FetchPathwayRequest request) {
        return asAt(request).map(ShardedPathwayReader::outlined).orElse(null);
    }

    /**
     * The constraints of the node at the requested path, in the pathway as it stood at the moment the
     * wrapped request names.
     *
     * @param request the pathway, the moment and the path of the node.
     * @return the node's constraints, or null where the document holds no pathway of that name or the
     * pathway then had no node at that path.
     * @throws EntityServiceException when the request names no pathway or no node.
     */
    public Map<String, Constraint> fetchConstraints(final FetchConstraintsRequest request) {
        final FetchPathwayRequest pathwayRequest = request.getPathwayRequest();
        final List<String> path = request.getNodePath();
        if (pathwayRequest == null || NullSafe.isEmptyCollection(path)) {
            throw new EntityServiceException("No pathway or node was named");
        }
        return asAt(pathwayRequest)
                .map(PathwayAsAt::getPathway)
                .map(Pathway::getRoot)
                .map(root -> find(root, node -> Objects.equals(path, node.getNodePath())))
                .map(node -> NullSafe.map(node.getConstraints()))
                .orElse(null);
    }

    private Optional<PathwayAsAt> asAt(final FetchPathwayRequest request) {
        return shardedPathwayReader.fetchPathwayAsAt(doc(request.getPathwaysDocRef()), request.getName(),
                request.getTimeRange(), request.getToSequence());
    }

    /**
     * Forgets one learnt pathway, there and then.
     *
     * <p>Nothing writes to the model on the shared store directly: a shard is taken down, worked on
     * locally and put back, and only the holder of that shard's cluster lock may do it. So this takes
     * the same lock the job that applies traces takes. That job holds a shard for at most
     * {@link PathwaysProcessor#MAX_TIME_PER_HOLD} and asks for the lock without waiting, so it stands
     * aside for this rather than this queueing behind a whole cycle of it; waiting here is bounded by
     * the configured cluster lock timeout, after which the attempt fails and says who was holding it.
     *
     * <p>A pathway is keyed on its name and the name decides its shard, so this is one shard. Its
     * history is spread over that shard's live copy and every week bucket the narrowing has moved
     * older records into, and nothing says which buckets hold this pathway, so every bucket of the
     * shard is copied down and searched. Only the buckets that had something removed are published
     * back.
     *
     * <p>The buckets are cleared before the live shard. If one fails, the model is still in the live
     * shard, so the pathway is still listed and the delete can be asked for again; done the other way
     * round, it would vanish from the list with its archived history left where nothing can reach it.
     *
     * <p>What is forgotten can be learnt again. The next trace down this path builds the pathway
     * afresh, which is the point: this is for a model that has learnt something wrong, not for
     * keeping a pathway out of the model.
     */
    public Boolean deletePathway(final DeletePathway deletePathway) {
        final PathwaysDoc doc = editable(deletePathway.getDocRef());
        final String name = deletePathway.getName();
        final SharedFileStoreSettings settings = doc.getSharedFileStore();
        if (settings == null
            || NullSafe.isBlankString(settings.getSharedPath())
            || NullSafe.isBlankString(name)) {
            return Boolean.FALSE;
        }

        final byte[] pathwayKey = name.getBytes(StandardCharsets.UTF_8);
        final AtomicBoolean removed = new AtomicBoolean();
        locked(doc, name, shard -> {
            for (final String week : shardStore.archivedWeeks(doc, shard)) {
                shardStore.withBucket(doc, shard, week,
                        db -> removeFromBucket(db, doc.getUuid(), name, week, pathwayKey));
            }
            shardStore.withShard(doc, shard,
                    localDir -> removeFromShard(localDir, doc.getUuid(), name, pathwayKey, removed));
        });
        return removed.get();
    }

    // The document, once it is known to exist and the user may change it.
    private PathwaysDoc editable(final DocRef docRef) {
        final PathwaysDoc doc = pathwaysStore.readDocument(docRef);
        if (doc == null) {
            throw new DocumentNotFoundException(docRef);
        }
        final DocRef ref = doc.asDocRef();
        if (!securityContext.hasDocumentPermission(ref, DocumentPermission.EDIT)) {
            throw new PermissionException(
                    securityContext.getUserRef(),
                    LogUtil.message("You are not authorised to change {}", ref));
        }
        return doc;
    }

    // The editable document, once it is also known to name a shared file store for the edit to reach.
    private PathwaysDoc editableShared(final DocRef docRef) {
        final PathwaysDoc doc = editable(docRef);
        final SharedFileStoreSettings settings = doc.getSharedFileStore();
        if (settings == null || NullSafe.isBlankString(settings.getSharedPath())) {
            throw new EntityServiceException("'" + doc.getName() + "' names no shared file store");
        }
        return doc;
    }

    // Runs the work, given the shard the pathway's name routes to, while holding that shard's cluster
    // lock. The document must name a shared file store.
    private void locked(final PathwaysDoc doc,
                        final String name,
                        final ThrowingConsumer<Integer, IOException> work) {
        final int shard = ShardKeyRouter.computeShardIndex(name,
                Math.max(1, doc.getSharedFileStore().getShardCount()));
        clusterLockService.lock(PathwaysProcessor.lockName(doc.getUuid(), shard), () -> {
            try {
                work.accept(shard);
            } catch (final IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    // Everything the live shard holds about this pathway: what it learnt, its violations and all of its
    // history. Said to have changed the shard only where something was actually taken out, so a
    // pathway that was not there does not have the model written back for nothing.
    private boolean removeFromShard(final Path localDir,
                                    final String docUuid,
                                    final String name,
                                    final byte[] pathwayKey,
                                    final AtomicBoolean removed) {
        try (final PathwaysDb db = PathwaysDb.create(localDir, byteBuffers, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                final boolean[] went = {false};
                withKey(pathwayKey, key -> went[0] = db.getPathways().delete(writer, key));
                final int history = removeHistory(writer, db, pathwayKey);
                final int violations = violationLog.removeAll(writer, db.getViolations(), pathwayKey);
                writer.commit();
                removed.set(went[0]);
                LOGGER.info(() -> LogUtil.message(
                        "Removed pathway {} in document {}: {} model, {} history row(s), {} violation row(s)",
                        name, docUuid, went[0] ? "1" : "0", history, violations));
                return went[0] || history > 0 || violations > 0;
            }
        }
    }

    private boolean removeFromBucket(final PathwaysDb db,
                                     final String docUuid,
                                     final String name,
                                     final String week,
                                     final byte[] pathwayKey) {
        try (final LmdbWriter writer = db.createWriter()) {
            final int history = removeHistory(writer, db, pathwayKey);
            writer.commit();
            if (history > 0) {
                LOGGER.info(() -> LogUtil.message(
                        "Removed pathway {} in document {} from the {} bucket: {} history row(s)",
                        name, docUuid, week, history));
            }
            return history > 0;
        }
    }

    /**
     * Deletes one node of a learnt pathway, and everything under it, with change rows that let a wind
     * back put each node back as it was. A trace that carries it again adds it as a new node. Every
     * path that runs through a deleted node is dropped.
     *
     * <p>Takes the same shard lock as {@link #deletePathway}. Only the live shard is changed: the
     * week buckets hold history, which this adds to rather than rewrites.
     *
     * @return whether anything was removed. Never the root, because removing that is deleting the
     * pathway, and never a node already gone.
     */
    public Boolean removeNode(final RemoveNode removeNode) {
        final PathwaysDoc doc = editable(removeNode.getDocRef());
        final String name = removeNode.getName();
        final String uuid = removeNode.getNodeUuid();
        final SharedFileStoreSettings settings = doc.getSharedFileStore();
        if (settings == null
            || NullSafe.isBlankString(settings.getSharedPath())
            || NullSafe.isBlankString(name)
            || NullSafe.isBlankString(uuid)) {
            return Boolean.FALSE;
        }

        final byte[] pathwayKey = name.getBytes(StandardCharsets.UTF_8);
        final AtomicBoolean removed = new AtomicBoolean();
        locked(doc, name, shard -> shardStore.withShard(doc, shard, localDir -> {
            removed.set(removeFromModel(localDir, doc.getUuid(), name, pathwayKey, uuid));
            return removed.get();
        }));
        return removed.get();
    }

    // Not private so that what it does to a shard can be tested without a cluster lock and a document
    // store standing behind it.
    boolean removeFromModel(final Path localDir,
                            final String docUuid,
                            final String name,
                            final byte[] pathwayKey,
                            final String uuid) {
        try (final PathwaysDb db = PathwaysDb.create(localDir, byteBuffers, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                final Pathway pathway = stored(writer, db, pathwayKey);
                final PathNode root = NullSafe.get(pathway, Pathway::getRoot);
                if (root == null || uuid.equals(root.getUuid())) {
                    return false;
                }
                final PathNode target = find(root, uuid);
                if (target == null) {
                    return false;
                }

                final List<PathwayMutation> mutations = new ArrayList<>();
                final Pathway updated = removed(pathway, target, NanoTimeUtil.fromInstant(Instant.now()),
                        mutations);
                save(writer, db, pathwayKey, updated, mutations);
                LOGGER.info(() -> LogUtil.message("Removed {} node(s) from pathway {} in document {} at node {}",
                        uuids(target).size(), name, docUuid, uuid));
                return true;
            }
        }
    }

    private static Pathway removed(final Pathway pathway,
                                   final PathNode node,
                                   final NanoTime now,
                                   final List<PathwayMutation> mutations) {
        final PathNode root = MutationLog.delete(pathway.getRoot(), node, MutationType.NODE_REMOVED, now,
                mutations);
        final Paths paths = withoutPathsThrough(pathway.getPaths(), uuids(node), root, now, mutations);
        return pathway.copy().root(MutationLog.counted(root, mutations)).paths(paths).build();
    }

    private static Set<String> uuids(final PathNode node) {
        final Set<String> uuids = new HashSet<>();
        uuids.add(node.getUuid());
        NullSafe.list(node.getChildren()).forEach(child -> uuids.addAll(uuids(child)));
        return uuids;
    }

    // Read on the write transaction, so what is changed is what this transaction goes on to write over.
    private Pathway stored(final LmdbWriter writer, final PathwaysDb db, final byte[] pathwayKey) {
        final Pathway[] found = {null};
        withKey(pathwayKey, key -> found[0] = db.getPathways().get(writer.getWriteTxn(), key,
                value -> value == null
                        ? null
                        : pathwaySerde.readPathway(value)));
        return found[0];
    }

    private void save(final LmdbWriter writer,
                      final PathwaysDb db,
                      final byte[] pathwayKey,
                      final Pathway updated,
                      final List<PathwayMutation> mutations) {
        byteBuffers.useBytes(pathwayKey, (Consumer<ByteBuffer>) keyByteBuffer ->
                pathwaySerde.writePathway(updated, 0, valueByteBuffer ->
                        db.getPathways().insert(writer, keyByteBuffer, valueByteBuffer)));
        final PathwayHistory history = mutationLog.history(writer, db, pathwayKey);
        mutationLog.append(writer, db, pathwayKey, mutations, updated.getRoot(), -1, history);
        mutationLog.writeCounts(writer, db, pathwayKey, history);
        writer.commit();
    }

    /**
     * Removes the named constraints from one node of a learnt pathway, with a change row for each.
     * The next trace that carries one of them learns it again.
     *
     * <p>Takes the same shard lock as {@link #removeNode}.
     *
     * @return whether anything was removed. False when the node has been removed, or holds none of the
     * named constraints, since the caller last saw it.
     */
    public Boolean removeConstraints(final RemoveConstraints removeConstraints) {
        final PathwaysDoc doc = editable(removeConstraints.getDocRef());
        final String name = removeConstraints.getName();
        final String uuid = removeConstraints.getNodeUuid();
        final SharedFileStoreSettings settings = doc.getSharedFileStore();
        if (settings == null
            || NullSafe.isBlankString(settings.getSharedPath())
            || NullSafe.isBlankString(name)
            || NullSafe.isBlankString(uuid)) {
            return Boolean.FALSE;
        }

        final byte[] pathwayKey = name.getBytes(StandardCharsets.UTF_8);
        final AtomicBoolean removed = new AtomicBoolean();
        locked(doc, name, shard -> shardStore.withShard(doc, shard, localDir -> {
            removed.set(removeConstraintsFromModel(localDir, doc.getUuid(), name, pathwayKey, uuid,
                    removeConstraints.getConstraints()));
            return removed.get();
        }));
        return removed.get();
    }

    // Not private so that what it does to a shard can be tested without a cluster lock and a document
    // store standing behind it.
    boolean removeConstraintsFromModel(final Path localDir,
                                       final String docUuid,
                                       final String name,
                                       final byte[] pathwayKey,
                                       final String uuid,
                                       final List<String> names) {
        try (final PathwaysDb db = PathwaysDb.create(localDir, byteBuffers, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                final Pathway pathway = stored(writer, db, pathwayKey);
                final PathNode root = NullSafe.get(pathway, Pathway::getRoot);
                final PathNode target = root == null
                        ? null
                        : find(root, uuid);
                if (target == null) {
                    return false;
                }

                final NanoTime now = NanoTimeUtil.fromInstant(Instant.now());
                final List<PathwayMutation> mutations = new ArrayList<>();
                final Map<String, Constraint> kept = new HashMap<>(NullSafe.map(target.getConstraints()));
                for (final String constraintName : NullSafe.list(names)) {
                    final Constraint constraint = kept.remove(constraintName);
                    if (constraint != null) {
                        mutations.add(MutationLog.removal(target, constraint, now));
                    }
                }
                if (mutations.isEmpty()) {
                    return false;
                }

                final PathNode changed = target.copy().constraints(kept).build();
                final PathNode newRoot = MutationLog.counted(replace(root, uuid, changed), mutations);
                save(writer, db, pathwayKey, pathway.copy().root(newRoot).build(), mutations);
                LOGGER.info(() -> LogUtil.message(
                        "Removed {} constraint(s) from pathway {} in document {} at node {}",
                        mutations.size(), name, docUuid, uuid));
                return true;
            }
        }
    }

    /**
     * Adds one constraint to a node of a learnt pathway, or changes the value or optional flag of one
     * the node has, with a change row for each thing changed.
     *
     * <p>Takes the same shard lock as {@link #removeNode}, after checking the submitted constraint, so a
     * constraint with no name, a new name or an invalid value is refused without taking the lock.
     *
     * @return whether anything changed. False when the constraint asked for is the one the node holds.
     * @throws EntityServiceException when the edit is refused, with the reason as its message.
     */
    public Boolean editConstraint(final EditConstraint editConstraint) {
        final PathwaysDoc doc = editableShared(editConstraint.getDocRef());
        final String name = editConstraint.getName();
        final String uuid = editConstraint.getNodeUuid();
        if (NullSafe.isBlankString(name) || NullSafe.isBlankString(uuid)) {
            throw new EntityServiceException("No pathway or node was named");
        }
        check(editConstraint.getPrevious(), editConstraint.getConstraint());

        final byte[] pathwayKey = name.getBytes(StandardCharsets.UTF_8);
        final AtomicBoolean changed = new AtomicBoolean();
        locked(doc, name, shard -> shardStore.withShard(doc, shard, localDir -> {
            changed.set(editConstraintInModel(localDir, doc.getUuid(), name, pathwayKey, uuid,
                    editConstraint.getPrevious(), editConstraint.getConstraint()));
            return changed.get();
        }));
        return changed.get();
    }

    // Not private so that what it does to a shard can be tested without a cluster lock and a document
    // store standing behind it.
    boolean editConstraintInModel(final Path localDir,
                                  final String docUuid,
                                  final String name,
                                  final byte[] pathwayKey,
                                  final String uuid,
                                  final Constraint previous,
                                  final Constraint constraint) {
        check(previous, constraint);
        try (final PathwaysDb db = PathwaysDb.create(localDir, byteBuffers, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                final Pathway pathway = stored(writer, db, pathwayKey);
                final PathNode root = NullSafe.get(pathway, Pathway::getRoot);
                final PathNode target = root == null
                        ? null
                        : find(root, uuid);
                if (target == null) {
                    throw new EntityServiceException("The node is no longer in pathway '" + name + "'");
                }

                final String constraintName = constraint.getName();
                final Map<String, Constraint> constraints = new HashMap<>(NullSafe.map(target.getConstraints()));
                final Constraint held = constraints.get(constraintName);
                if (previous == null && held != null) {
                    throw new EntityServiceException("The node '" + target.getName()
                                                     + "' already has a constraint named '" + constraintName + "'");
                }
                if (previous != null && held == null) {
                    throw new EntityServiceException("The node '" + target.getName()
                                                     + "' no longer has a constraint named '" + constraintName + "'");
                }
                if (previous != null && !previous.equals(held)) {
                    throw new EntityServiceException("Constraint '" + constraintName + "' has changed since it "
                                                     + "was opened. It is now " + held.getValue()
                                                     + (held.isOptional() ? ", optional" : ", required"));
                }
                if (constraint.equals(held)) {
                    return false;
                }

                final NanoTime now = NanoTimeUtil.fromInstant(Instant.now());
                final List<PathwayMutation> mutations = new ArrayList<>();
                put(target, constraints, constraint, now, mutations);
                final PathNode edited = target.copy().constraints(constraints).build();
                final PathNode newRoot = MutationLog.counted(replace(root, uuid, edited), mutations);
                save(writer, db, pathwayKey, pathway.copy().root(newRoot).build(), mutations);
                LOGGER.info(() -> LogUtil.message("Edited constraint {} of pathway {} in document {} at node {}",
                        constraintName, name, docUuid, uuid));
                return true;
            }
        }
    }

    /**
     * Sets the locks of a learnt pathway, of one of its nodes, or of one constraint of a node. Locks are
     * not part of the change history, so no change row is written.
     *
     * <p>Takes the same shard lock as {@link #removeNode}.
     *
     * @return whether anything changed. False when the target already holds these locks.
     * @throws EntityServiceException when the edit is refused, with the reason as its message.
     */
    public Boolean editLocks(final EditLocks editLocks) {
        final PathwaysDoc doc = editableShared(editLocks.getDocRef());
        final String name = editLocks.getName();
        if (NullSafe.isBlankString(name)) {
            throw new EntityServiceException("No pathway was named");
        }
        checkLockTarget(editLocks.getNodeUuid(), editLocks.getConstraint());

        final byte[] pathwayKey = name.getBytes(StandardCharsets.UTF_8);
        final AtomicBoolean changed = new AtomicBoolean();
        locked(doc, name, shard -> shardStore.withShard(doc, shard, localDir -> {
            changed.set(editLocksInModel(localDir, doc.getUuid(), name, pathwayKey, editLocks.getNodeUuid(),
                    editLocks.getConstraint(), editLocks.getLocks()));
            return changed.get();
        }));
        return changed.get();
    }

    // Not private so that what it does to a shard can be tested without a cluster lock and a document
    // store standing behind it.
    boolean editLocksInModel(final Path localDir,
                             final String docUuid,
                             final String name,
                             final byte[] pathwayKey,
                             final String uuid,
                             final String constraintName,
                             final PathwayLocks locks) {
        checkLockTarget(uuid, constraintName);
        try (final PathwaysDb db = PathwaysDb.create(localDir, byteBuffers, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                final Pathway pathway = stored(writer, db, pathwayKey);
                if (pathway == null) {
                    throw new EntityServiceException("There is no pathway '" + name + "'");
                }
                final Optional<Pathway> updated = withLocks(pathway, name, uuid, constraintName, locks);
                if (updated.isEmpty()) {
                    return false;
                }
                save(writer, db, pathwayKey, updated.get(), List.of());
                LOGGER.info(() -> LogUtil.message("Set locks of pathway {} in document {} at node {}, constraint {}",
                        name, docUuid, uuid, constraintName));
                return true;
            }
        }
    }

    // A constraint is named on a node, so naming one without a node names nothing.
    private static void checkLockTarget(final String uuid, final String constraintName) {
        if (NullSafe.isBlankString(uuid) && constraintName != null) {
            throw new EntityServiceException("Constraint '" + constraintName + "' was named without its node");
        }
    }

    // A constraint keeps only its mutation lock, the only one that means anything to it.
    private static PathwayLocks constraintLocks(final PathwayLocks locks) {
        return locks == null || locks.isAllowConstraintMutation()
                ? null
                : PathwayLocks.builder().allowConstraintMutation(false).build();
    }

    private static Optional<Pathway> withLocks(final Pathway pathway,
                                               final String name,
                                               final String uuid,
                                               final String constraintName,
                                               final PathwayLocks locks) {
        if (uuid == null) {
            return Objects.equals(pathway.getLocks(), locks)
                    ? Optional.empty()
                    : Optional.of(pathway.copy().locks(locks).build());
        }
        final PathNode root = pathway.getRoot();
        final PathNode target = root == null
                ? null
                : find(root, uuid);
        if (target == null) {
            throw new EntityServiceException("The node is no longer in pathway '" + name + "'");
        }
        final PathNode edited;
        if (constraintName == null) {
            if (Objects.equals(target.getLocks(), locks)) {
                return Optional.empty();
            }
            edited = target.copy().locks(locks).build();
        } else {
            final Map<String, Constraint> constraints = new HashMap<>(NullSafe.map(target.getConstraints()));
            final Constraint held = constraints.get(constraintName);
            if (held == null) {
                throw new EntityServiceException("The node '" + target.getName()
                                                 + "' no longer has a constraint named '" + constraintName + "'");
            }
            final PathwayLocks wanted = constraintLocks(locks);
            if (Objects.equals(constraintLocks(held.getLocks()), wanted)) {
                return Optional.empty();
            }
            constraints.put(constraintName, held.copy().locks(wanted).build());
            edited = target.copy().constraints(constraints).build();
        }
        return Optional.of(pathway.copy().root(replace(root, uuid, edited)).build());
    }

    /**
     * Puts one node of a learnt pathway back as it stood just after the change given: its uuid and
     * constraints from the model wound back to that change, its use figures from the reading taken at
     * it, and its change figures counted from the change rows up to it. A deleted node is restored,
     * with any deleted nodes above it, and a node of the same name standing in its place is deleted
     * first. Nodes under it are left as they are, and paths dropped when it was deleted are not put
     * back.
     *
     * <p>Takes the same shard lock as {@link #removeNode}, and reads the pathway's change rows from the
     * live shard and every week bucket while holding it, so none move between the two part way
     * through. Rows leave a bucket only when the whole pathway is deleted, so every row after the change
     * is there to wind back.
     *
     * @return whether anything changed. False when the node is live and already holds the
     * constraints it held at that change.
     * @throws EntityServiceException when the rollback is refused, with the reason as its message.
     */
    public Boolean rollbackNode(final RollbackNode rollbackNode) {
        final PathwaysDoc doc = editableShared(rollbackNode.getDocRef());
        final String name = rollbackNode.getName();
        final String uuid = rollbackNode.getNodeUuid();
        if (NullSafe.isBlankString(name) || NullSafe.isBlankString(uuid)) {
            throw new EntityServiceException("No pathway or node was named");
        }

        final byte[] pathwayKey = name.getBytes(StandardCharsets.UTF_8);
        final AtomicBoolean changed = new AtomicBoolean();
        locked(doc, name, shard -> {
            final List<PathwayMutation> archivedChanges = new ArrayList<>();
            final List<PathwayUsage> archivedUsage = new ArrayList<>();
            for (final String week : shardStore.archivedWeeks(doc, shard)) {
                shardStore.readBucket(doc, shard, week, db -> {
                    archivedChanges.addAll(mutationLog.read(db.getMutations(), pathwayKey));
                    archivedUsage.addAll(mutationLog.readUsage(db.getMutations(), pathwayKey));
                    return null;
                });
            }
            shardStore.withShard(doc, shard, localDir -> {
                changed.set(rollbackNodeInModel(localDir, doc.getUuid(), name, pathwayKey, uuid,
                        rollbackNode.getPrevious(), rollbackNode.getToSequence(), archivedChanges,
                        archivedUsage));
                return changed.get();
            });
        });
        return changed.get();
    }

    // Not private so that what it does to a shard can be tested without a cluster lock and a document
    // store standing behind it. Rows go root first, each restored node's own row before its constraint
    // rows, so a wind back taking them off newest first deletes the restored nodes deepest first.
    boolean rollbackNodeInModel(final Path localDir,
                                final String docUuid,
                                final String name,
                                final byte[] pathwayKey,
                                final String uuid,
                                final Map<String, Constraint> previous,
                                final long toSequence,
                                final List<PathwayMutation> archivedChanges,
                                final List<PathwayUsage> archivedUsage) {
        try (final PathwaysDb db = PathwaysDb.create(localDir, byteBuffers, false)) {
            final List<PathwayMutation> rows = ShardedPathwayReader.joinedChanges(
                    mutationLog.read(db.getMutations(), pathwayKey), archivedChanges);
            final List<PathwayUsage> usage = ShardedPathwayReader.joinedUsage(
                    mutationLog.readUsage(db.getMutations(), pathwayKey), archivedUsage);
            try (final LmdbWriter writer = db.createWriter()) {
                final Pathway pathway = stored(writer, db, pathwayKey);
                final PathNode root = NullSafe.get(pathway, Pathway::getRoot);
                final PathNode then = root == null
                        ? null
                        : PathwayReplay.rewind(root, ShardedPathwayReader.after(rows, toSequence));
                final List<PathNode> chain = new ArrayList<>();
                final boolean wasThere = chain(then, uuid, chain);
                if (!wasThere || find(root, chain.getFirst().getUuid()) == null) {
                    throw new EntityServiceException("The node was not in pathway '" + name
                                                     + "' at this change");
                }
                final PathNode was = chain.getLast();
                final PathNode node = find(root, uuid);
                final Map<String, Constraint> held = node == null
                        ? Map.of()
                        : NullSafe.map(node.getConstraints());
                if (!held.equals(NullSafe.map(previous))) {
                    throw new EntityServiceException("The node '" + was.getName() + "' has changed since it "
                                                     + "was drawn");
                }

                final NanoTime now = NanoTimeUtil.fromInstant(Instant.now());
                final List<PathwayMutation> mutations = new ArrayList<>();
                final int first = missing(root, chain);
                Pathway updated = pathway;
                if (first < chain.size()) {
                    final PathNode inTheWay = child(find(root, chain.get(first - 1).getUuid()),
                            chain.get(first).getName());
                    if (inTheWay != null) {
                        updated = removed(updated, inTheWay, now, mutations);
                    }
                }
                final int applied = mutations.size();
                final List<PathNode> brought = chain.subList(Math.min(first, chain.size() - 1), chain.size());
                for (final PathNode each : brought) {
                    final PathNode live = find(updated.getRoot(), each.getUuid());
                    if (live == null) {
                        mutations.add(MutationLog.change(each, MutationType.NODE_RESTORED, now));
                    }
                    constraintRows(each, NullSafe.getOrElse(live, PathNode::getConstraints, Map.of()), now,
                            mutations);
                }
                if (mutations.isEmpty()) {
                    return false;
                }

                PathNode newRoot = updated.getRoot();
                for (final PathwayMutation row : mutations.subList(applied, mutations.size())) {
                    newRoot = PathwayReplay.apply(newRoot, row);
                }
                final MutationCounts counts = MutationCounts.of(rows, toSequence);
                final Map<String, NodeUsage> used = MutationLog.usageByUuid(usage, toSequence);
                for (final PathNode each : brought) {
                    newRoot = replace(newRoot, each.getUuid(), asItWas(find(newRoot, each.getUuid()), counts, used));
                }
                save(writer, db, pathwayKey, updated.copy().root(newRoot).build(), mutations);
                LOGGER.info(() -> LogUtil.message("Rolled back node {} of pathway {} in document {} to change {}",
                        uuid, name, docUuid, toSequence));
                return true;
            }
        }
    }

    // Sets one constraint on a node's constraints, with a change row for its value and one for its
    // optional flag where each differs from the one held.
    private static void put(final PathNode node,
                            final Map<String, Constraint> constraints,
                            final Constraint constraint,
                            final NanoTime now,
                            final List<PathwayMutation> mutations) {
        final String constraintName = constraint.getName();
        final Constraint held = constraints.get(constraintName);
        final ConstraintValue was = NullSafe.get(held, Constraint::getValue);
        if (!constraint.getValue().equals(was)) {
            mutations.add(new PathwayMutation(0L, now, now, -1, null, null, node.getNodePath(),
                    node.getUuid(), constraintName, MutationType.CONSTRAINT_EDITED,
                    constraint.isOptional(), was, constraint.getValue()));
        }
        if (held != null && held.isOptional() != constraint.isOptional()) {
            mutations.add(new PathwayMutation(0L, now, now, -1, null, null, node.getNodePath(),
                    node.getUuid(), constraintName, MutationType.CONSTRAINT_OPTIONAL_EDITED,
                    constraint.isOptional(), constraint.getValue(), constraint.getValue()));
        }
        constraints.put(constraintName, held == null
                ? new Constraint(constraintName, constraint.getValue(), constraint.isOptional())
                : held.copy().value(constraint.getValue()).optional(constraint.isOptional()).build());
    }

    private static void constraintRows(final PathNode was,
                                       final Map<String, Constraint> held,
                                       final NanoTime now,
                                       final List<PathwayMutation> mutations) {
        final Map<String, Constraint> wanted = NullSafe.map(was.getConstraints());
        final Map<String, Constraint> constraints = new HashMap<>(held);
        held.forEach((constraintName, constraint) -> {
            if (!wanted.containsKey(constraintName)) {
                mutations.add(MutationLog.removal(was, constraint, now));
            }
        });
        wanted.values().forEach(constraint -> put(was, constraints, constraint, now, mutations));
    }

    private static PathNode asItWas(final PathNode node,
                                    final MutationCounts counts,
                                    final Map<String, NodeUsage> used) {
        final NodeChange change = counts.node(node.getNodePath());
        final NodeUsage usage = used.get(node.getUuid());
        return node.copy()
                .timesUsed(NullSafe.getOrElse(usage, NodeUsage::getTimesUsed, 0L))
                .lastUsedTime(NullSafe.get(usage, NodeUsage::getLastUsedTime))
                .timesChanged(NullSafe.getOrElse(change, NodeChange::getCount, 0L))
                .lastChangedTime(NullSafe.get(change, NodeChange::getLastUpdated))
                .build();
    }

    private static boolean chain(final PathNode node, final String uuid, final List<PathNode> chain) {
        if (node == null) {
            return false;
        }
        chain.add(node);
        if (uuid.equals(node.getUuid())) {
            return true;
        }
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            if (chain(child, uuid, chain)) {
                return true;
            }
        }
        chain.removeLast();
        return false;
    }

    private static int missing(final PathNode root, final List<PathNode> chain) {
        for (int i = 0; i < chain.size(); i++) {
            if (find(root, chain.get(i).getUuid()) == null) {
                return i;
            }
        }
        return chain.size();
    }

    private static PathNode child(final PathNode node, final String name) {
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            if (name.equals(child.getName())) {
                return child;
            }
        }
        return null;
    }

    private static void check(final Constraint previous, final Constraint constraint) {
        if (constraint == null || NullSafe.isBlankString(constraint.getName())) {
            throw new EntityServiceException("A constraint must have a name");
        }
        if (previous != null && !constraint.getName().equals(previous.getName())) {
            throw new EntityServiceException("A constraint cannot be renamed");
        }
        final String problem = problem(constraint.getValue());
        if (problem != null) {
            throw new EntityServiceException("Constraint '" + constraint.getName() + "' " + problem);
        }
    }

    // What is wrong with a value, or null where it can be stored as it is.
    private static String problem(final ConstraintValue value) {
        if (value == null) {
            return "has no value";
        }
        if (value instanceof final AbstractValue<?> single) {
            if (single.getValue() == null) {
                return "has no value";
            }
            if (value instanceof final Regex regex) {
                try {
                    NodeMutatorImpl.compile(regex.getValue());
                } catch (final PatternSyntaxException e) {
                    return "is not a valid regular expression: " + e.getDescription();
                }
            }
        } else if (value instanceof final AbstractSet<?> set) {
            if (NullSafe.isEmptyCollection(set.getSet())) {
                return "has an empty set";
            }
            if (set.getSet().stream().anyMatch(Objects::isNull)) {
                return "has an empty value in its set";
            }
        } else if (value instanceof final NanoTimeRange range) {
            if (range.getMin() == null && range.getMax() == null) {
                return "has neither a minimum nor a maximum";
            }
            if (range.getMin() != null && range.getMax() != null && range.getMin().isGreaterThan(range.getMax())) {
                return "has a minimum greater than its maximum";
            }
        } else if (value instanceof final AbstractRange<?> range) {
            if (range.getMin() == null || range.getMax() == null) {
                return "needs both a minimum and a maximum";
            }
            if (greater(range.getMin(), range.getMax())) {
                return "has a minimum greater than its maximum";
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static boolean greater(final Object min, final Object max) {
        return ((Comparable<Object>) min).compareTo(max) > 0;
    }

    private static PathNode replace(final PathNode node, final String uuid, final PathNode with) {
        if (uuid.equals(node.getUuid())) {
            return with;
        }
        final List<PathNode> children = new ArrayList<>();
        NullSafe.list(node.getChildren()).forEach(child -> children.add(replace(child, uuid, with)));
        return node.copy().children(children).build();
    }

    private static PathNode find(final PathNode node, final String uuid) {
        return find(node, each -> uuid.equals(each.getUuid()));
    }

    private static PathNode find(final PathNode node, final Predicate<PathNode> test) {
        if (test.test(node)) {
            return node;
        }
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            final PathNode found = find(child, test);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    // The paths with every one that runs through a removed node left out. The shapes they were built
    // from stay where they are, as they do when the narrowing drops a path, because the paths that
    // remain name shapes by position.
    private static Paths withoutPathsThrough(final Paths paths,
                                             final Set<String> gone,
                                             final PathNode root,
                                             final NanoTime now,
                                             final List<PathwayMutation> mutations) {
        if (paths == null) {
            return null;
        }
        final Map<Integer, Boolean> known = new HashMap<>();
        final List<PathUse> kept = new ArrayList<>();
        for (final PathUse path : NullSafe.list(paths.getPaths())) {
            if (reaches(path.getRoot(), paths, gone, known)) {
                mutations.add(new PathwayMutation(0L, now, now, -1, null, null, root.getNodePath(),
                        null, null, MutationType.PATH_DROPPED, false, null, null));
            } else {
                kept.add(path);
            }
        }
        return kept.size() == NullSafe.list(paths.getPaths()).size()
                ? paths
                : new Paths(paths.getNodes(), paths.getSteps(), kept, paths.getSources());
    }

    // Whether a shape, or any shape under it, is a visit to a removed node. Answers are kept by shape,
    // because paths share shapes and a pathway can hold many of them.
    private static boolean reaches(final int shape,
                                   final Paths paths,
                                   final Set<String> gone,
                                   final Map<Integer, Boolean> known) {
        final List<PathStep> steps = NullSafe.list(paths.getSteps());
        if (shape < 0 || shape >= steps.size()) {
            return false;
        }
        final Boolean answer = known.get(shape);
        if (answer != null) {
            return answer;
        }
        final PathStep step = steps.get(shape);
        final List<String> nodes = NullSafe.list(paths.getNodes());
        boolean result = step.getNode() >= 0
                         && step.getNode() < nodes.size()
                         && gone.contains(nodes.get(step.getNode()));
        for (final Integer child : step.getSteps()) {
            if (result) {
                break;
            }
            result = reaches(child, paths, gone, known);
        }
        known.put(shape, result);
        return result;
    }

    // Every row about one pathway other than its model: each change and usage reading, each day's
    // record of what went through it, the index of which of those days are in a bucket, and the
    // fingerprints of the days a bucket took. The day-index is filled only in the shard and
    // archived-days only in buckets, so in each place one of those deletes finds nothing.
    private int removeHistory(final LmdbWriter writer, final PathwaysDb db, final byte[] pathwayKey) {
        int rows = mutationLog.removeAll(writer, db.getMutations(), pathwayKey);
        rows += db.getObservedValues().deletePrefixed(writer, TraceProcessor.observedValuesPrefix(pathwayKey));
        rows += db.getArchivedDays().deletePrefixed(writer, TraceProcessor.observedValuesPrefix(pathwayKey));
        final boolean[] indexed = {false};
        withKey(pathwayKey, key -> indexed[0] = db.getDayIndex().delete(writer, key));
        return indexed[0]
                ? rows + 1
                : rows;
    }

    private static void withKey(final byte[] keyBytes, final Consumer<ByteBuffer> consumer) {
        final ByteBuffer keyBuffer = ByteBuffer.allocateDirect(keyBytes.length);
        keyBuffer.put(keyBytes).flip();
        consumer.accept(keyBuffer);
    }
}
