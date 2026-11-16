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
import stroom.docstore.api.DocumentNotFoundException;
import stroom.pathways.shared.AddPathway;
import stroom.pathways.shared.DeletePathway;
import stroom.pathways.shared.FetchPathwayRequest;
import stroom.pathways.shared.FindPathwayCriteria;
import stroom.pathways.shared.FindPathwayMutationCriteria;
import stroom.pathways.shared.FindPathwayViolationCriteria;
import stroom.pathways.shared.PathwayMutationResultPage;
import stroom.pathways.shared.PathwayResultPage;
import stroom.pathways.shared.PathwayViolationResultPage;
import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.UpdatePathway;
import stroom.pathways.shared.pathway.Pathway;
import stroom.pathways.shared.pathway.PathwayUsage;
import stroom.planb.impl.dao.LmdbWriter;
import stroom.planb.impl.dao.ShardKeyRouter;
import stroom.planb.impl.dao.trace.PathwaysDb;
import stroom.planb.shared.SharedFileStoreSettings;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;
import stroom.util.shared.NullSafe;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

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

    @Inject
    public PathwaysService(final ShardedPathwayReader shardedPathwayReader,
                           final PathwaysStore pathwaysStore,
                           final PathwaysShardStore shardStore,
                           final ClusterLockService clusterLockService,
                           final ByteBuffers byteBuffers,
                           final MutationLog mutationLog,
                           final ViolationLog violationLog,
                           final PathwaySerde pathwaySerde) {
        this.shardedPathwayReader = shardedPathwayReader;
        this.pathwaysStore = pathwaysStore;
        this.shardStore = shardStore;
        this.clusterLockService = clusterLockService;
        this.byteBuffers = byteBuffers;
        this.mutationLog = mutationLog;
        this.violationLog = violationLog;
        this.pathwaySerde = pathwaySerde;
    }

    public PathwayResultPage findPathways(final FindPathwayCriteria criteria) {
        final PathwaysDoc pathwaysDoc = pathwaysStore.readDocument(criteria.getDataSourceRef());
        if (pathwaysDoc == null) {
            throw new DocumentNotFoundException(criteria.getDataSourceRef());
        }

        // The model lives on the shared file store, split by operation name, so any node can answer
        // from it. Nothing has to work out which node holds it, and nothing has to be asked.
        return shardedPathwayReader.findPathways(pathwaysDoc, criteria);
    }

    public PathwayMutationResultPage findMutations(final FindPathwayMutationCriteria criteria) {
        final PathwaysDoc pathwaysDoc = pathwaysStore.readDocument(criteria.getPathwaysDocRef());
        if (pathwaysDoc == null) {
            throw new DocumentNotFoundException(criteria.getPathwaysDocRef());
        }
        return shardedPathwayReader.findMutations(pathwaysDoc, criteria);
    }

    public PathwayViolationResultPage findViolations(final FindPathwayViolationCriteria criteria) {
        final PathwaysDoc pathwaysDoc = pathwaysStore.readDocument(criteria.getPathwaysDocRef());
        if (pathwaysDoc == null) {
            throw new DocumentNotFoundException(criteria.getPathwaysDocRef());
        }
        return shardedPathwayReader.findViolations(pathwaysDoc, criteria);
    }

    public List<PathwayUsage> findUsage(final FindPathwayMutationCriteria criteria) {
        final PathwaysDoc pathwaysDoc = pathwaysStore.readDocument(criteria.getPathwaysDocRef());
        if (pathwaysDoc == null) {
            throw new DocumentNotFoundException(criteria.getPathwaysDocRef());
        }
        return shardedPathwayReader.findUsage(pathwaysDoc, criteria);
    }

    /**
     * One learnt pathway in full, for the tree. The list is served summaries instead, because a
     * pathway carries the whole model it has learnt and a page of them will not fit in memory.
     */
    public Pathway fetchPathway(final FetchPathwayRequest request) {
        final PathwaysDoc pathwaysDoc = pathwaysStore.readDocument(request.getPathwaysDocRef());
        if (pathwaysDoc == null) {
            throw new DocumentNotFoundException(request.getPathwaysDocRef());
        }
        return shardedPathwayReader.fetchPathway(pathwaysDoc, request.getName()).orElse(null);
    }

    public Boolean addPathway(final AddPathway addPathway) {
        throw new UnsupportedOperationException("Not implemented");
    }

    /**
     * Writes one learnt pathway back, there and then — how an edit made in the UI, such as a change to
     * its locks, reaches the model.
     *
     * <p>Takes the same shard cluster lock as the job that applies traces and the delete above, for the
     * same reason: nothing writes to the shared store directly, a shard is taken down, worked on locally
     * and put back, and only the lock holder may do it. A pathway is keyed on its name and the name
     * decides its shard, so this is one shard, once. The name the pathway is stored under is the one it
     * was fetched under, carried on the request, so an edit that happened to change the name still lands
     * on the right key.
     */
    public Boolean updatePathway(final UpdatePathway updatePathway) {
        final PathwaysDoc doc = pathwaysStore.readDocument(updatePathway.getDocRef());
        if (doc == null) {
            throw new DocumentNotFoundException(updatePathway.getDocRef());
        }
        final String name = updatePathway.getName();
        final Pathway pathway = updatePathway.getPathway();
        final SharedFileStoreSettings settings = doc.getSharedFileStore();
        if (settings == null
            || NullSafe.isBlankString(settings.getSharedPath())
            || NullSafe.isBlankString(name)
            || pathway == null) {
            return Boolean.FALSE;
        }

        final int shard = ShardKeyRouter.computeShardIndex(name, Math.max(1, settings.getShardCount()));
        clusterLockService.lock(PathwaysProcessor.lockName(doc.getUuid(), shard), () -> {
            try {
                shardStore.withShard(doc, shard, localDir -> writeToShard(localDir, name, pathway));
            } catch (final IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        return Boolean.TRUE;
    }

    // Writes the pathway under its name key, replacing whatever was there. Returns true so the shard is
    // always pushed back: the value has been rewritten whether or not any byte of it differs.
    private boolean writeToShard(final Path localDir, final String name, final Pathway pathway) {
        try (final PathwaysDb db = PathwaysDb.create(localDir, byteBuffers, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                withKey(name, keyBuffer ->
                        pathwaySerde.writePathway(pathway, 0, valueBuffer ->
                                db.getPathways().insert(writer, keyBuffer, valueBuffer)));
                writer.commit();
                return true;
            }
        }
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
     * <p>A pathway is keyed on its name and the name decides its shard, so this is one shard, once.
     *
     * <p>What is forgotten can be learnt again. The next trace down this path builds the pathway
     * afresh, which is the point: this is for a model that has learnt something wrong, not for
     * keeping a pathway out of the model.
     */
    public Boolean deletePathway(final DeletePathway deletePathway) {
        final PathwaysDoc doc = pathwaysStore.readDocument(deletePathway.getDocRef());
        if (doc == null) {
            throw new DocumentNotFoundException(deletePathway.getDocRef());
        }
        final String name = deletePathway.getName();
        final SharedFileStoreSettings settings = doc.getSharedFileStore();
        if (settings == null
            || NullSafe.isBlankString(settings.getSharedPath())
            || NullSafe.isBlankString(name)) {
            return Boolean.FALSE;
        }

        final int shard = ShardKeyRouter.computeShardIndex(name, Math.max(1, settings.getShardCount()));
        final AtomicBoolean removed = new AtomicBoolean();
        clusterLockService.lock(PathwaysProcessor.lockName(doc.getUuid(), shard), () -> {
            try {
                shardStore.withShard(doc, shard, localDir -> removeFromShard(localDir, name, removed));
            } catch (final IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        return removed.get();
    }

    // Everything the shard holds about this pathway: what it learnt, every change that taught it, and
    // every reading of how much had gone through it. Said to have changed the shard only where
    // something was actually taken out, so a pathway that was not there does not have the model
    // written back for nothing.
    private boolean removeFromShard(final Path localDir, final String name, final AtomicBoolean removed) {
        try (final PathwaysDb db = PathwaysDb.create(localDir, byteBuffers, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                final boolean[] went = {false};
                withKey(name, key -> went[0] = db.getPathways().delete(writer, key));
                final int history = mutationLog.removeAll(writer, db.getMutations(),
                        name.getBytes(StandardCharsets.UTF_8));
                final int violations = violationLog.removeAll(writer, db.getViolations(),
                        name.getBytes(StandardCharsets.UTF_8));
                writer.commit();
                removed.set(went[0]);
                LOGGER.info(() -> LogUtil.message(
                        "Removed pathway {}: {} model, {} history row(s), {} violation row(s)",
                        name, went[0] ? "1" : "0", history, violations));
                return went[0] || history > 0 || violations > 0;
            }
        }
    }

    private static void withKey(final String name, final Consumer<ByteBuffer> consumer) {
        final byte[] keyBytes = name.getBytes(StandardCharsets.UTF_8);
        final ByteBuffer keyBuffer = ByteBuffer.allocateDirect(keyBytes.length);
        keyBuffer.put(keyBytes).flip();
        consumer.accept(keyBuffer);
    }
}
