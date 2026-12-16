/*
 * Copyright 2026 Crown Copyright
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

import stroom.bytebuffer.impl6.ByteBufferFactoryImpl;
import stroom.bytebuffer.impl6.ByteBuffers;
import stroom.cluster.lock.api.ClusterLockService;
import stroom.pathways.shared.ChangeRow;
import stroom.pathways.shared.ChangeRowPage;
import stroom.pathways.shared.ChangeSet;
import stroom.pathways.shared.ChangeSetPage;
import stroom.pathways.shared.DeletePathway;
import stroom.pathways.shared.FetchConstraintsRequest;
import stroom.pathways.shared.FetchPathwayRequest;
import stroom.pathways.shared.FindChangeRowsRequest;
import stroom.pathways.shared.FindChangeSetsRequest;
import stroom.pathways.shared.FindPathwayViolationCriteria;
import stroom.pathways.shared.PathwayAsAt;
import stroom.pathways.shared.PathwayViolationResultPage;
import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.otel.trace.NanoDuration;
import stroom.pathways.shared.otel.trace.Span;
import stroom.pathways.shared.otel.trace.SpanKind;
import stroom.pathways.shared.otel.trace.Trace;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.DeniedLock;
import stroom.pathways.shared.pathway.HistoryBar;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathUse;
import stroom.pathways.shared.pathway.Pathway;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.planb.impl.PlanBPaths;
import stroom.planb.impl.dao.LmdbWriter;
import stroom.planb.impl.dao.ShardKeyRouter;
import stroom.planb.impl.dao.trace.PathwaysDb;
import stroom.planb.impl.fs.MergeCompletionStrategy;
import stroom.planb.impl.fs.SharedFileStorePublisher;
import stroom.planb.shared.SharedFileStoreSettings;
import stroom.planb.shared.StateType;
import stroom.query.api.TimeRange;
import stroom.security.api.SecurityContext;
import stroom.util.io.SimplePathCreator;
import stroom.util.shared.NullSafe;
import stroom.util.shared.PageRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Reading a model as it stood at a time whose changes have left the live shard.
 *
 * <p>The narrowing moves changes the window has passed into the bucket for the week they were
 * applied in. A wind-back has to pass through every change between the time asked for and now, so
 * the reader has to find them wherever they are. These say it gives the same answer either way.
 */
class TestReadingArchivedChanges {


    private static final ByteBufferFactoryImpl BYTE_BUFFER_FACTORY = new ByteBufferFactoryImpl();
    private static final ByteBuffers BYTE_BUFFERS = new ByteBuffers(BYTE_BUFFER_FACTORY);
    private static final String OPERATION = "ProcessorTaskCreatorJob.run";
    private static final long DAY_MS = 86_400_000L;
    private static final int SHARD_COUNT = 4;

    @TempDir
    Path tempDir;

    private PathwaysDoc doc;
    private PathwaysShardStore shardStore;
    private ShardedPathwayReader reader;
    private MutationLog mutationLog;
    private ViolationLog violationLog;
    private BucketArchiver bucketArchiver;

    @BeforeEach
    void setUp() throws IOException {
        final Path shared = Files.createDirectories(tempDir.resolve("pathways_shared"));
        doc = PathwaysDoc.builder()
                .uuid(UUID.randomUUID().toString())
                .name("Test Pathways")
                .sharedFileStore(new SharedFileStoreSettings(SHARD_COUNT, shared.toString()))
                .build();
        shardStore = new PathwaysShardStore(
                new SharedFileStorePublisher(
                        () -> "test-node",
                        BYTE_BUFFERS,
                        BYTE_BUFFER_FACTORY,
                        new PlanBPaths(tempDir.resolve("local_state")),
                        Map.<StateType, MergeCompletionStrategy>of()),
                BYTE_BUFFERS,
                new SimplePathCreator(() -> tempDir.resolve("local"), () -> tempDir.resolve("temp")));
        final PathwaySerde serde = new PathwaySerde(BYTE_BUFFER_FACTORY);
        mutationLog = new MutationLog(BYTE_BUFFERS, serde);
        violationLog = new ViolationLog(BYTE_BUFFERS, serde);
        reader = new ShardedPathwayReader(shardStore, serde, mutationLog, violationLog);
        bucketArchiver = new BucketArchiver(shardStore, BYTE_BUFFERS, serde);
    }

    @Test
    void aTimeIsAnsweredTheSameOnceItsChangesHaveMovedToABucket() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));
        apply(trace("c", 30));

        final long asAtMs = secondOfTheAppliedTimes();
        final Object wasWoundBackTo = durationOf(asAt(asAtMs));
        assertThat(wasWoundBackTo)
                .as("the fixture only says something if the time asked for is behind the model")
                .isNotEqualTo(durationOf(asAt(null)));

        final PathwayAsAt before = asAt(asAtMs);

        archiveChanges();

        assertThat(liveChanges())
                .as("the premise: the live shard no longer holds any of them")
                .isEmpty();
        final PathwayAsAt after = asAt(asAtMs);
        assertThat(durationOf(after))
                .as("the same answer, read out of the bucket instead")
                .isEqualTo(wasWoundBackTo);

        // Everything a drawing takes its sizes and colours from, not just the model's shape.
        // NodeChange has no equals, so compare what it carries.
        assertThat(changeCounts(after))
                .as("how busy each node has been with change, which is its size")
                .isEqualTo(changeCounts(before));
        assertThat(after.getUsage())
                .as("how much each node had been used, which is the link widths and the colours")
                .isEqualTo(before.getUsage());
        assertThat(after.getChangeCeiling()).isEqualTo(before.getChangeCeiling());
        assertThat(after.getUsageCeiling()).isEqualTo(before.getUsageCeiling());
        assertThat(after.getAsAt()).isEqualTo(before.getAsAt());
    }

    @Test
    void aMomentReadFromBothPlacesAtOnceIsStillRight() throws IOException {
        // The real shape once a window has passed: the older changes are in a bucket, the newer ones
        // are still in the shard, and the moment asked for sits among the archived ones.
        apply(withChildren("a", 10, 5, 7));
        apply(withChildren("b", 20, 9, 4));
        apply(withChildren("c", 30, 6, 12));
        final long asAtMs = secondOfTheAppliedTimes();
        final PathwayAsAt before = asAt(asAtMs);
        assertThat(before.getPathway().getRoot().getChildren())
                .as("the fixture only says something if there is more than one node to size")
                .hasSizeGreaterThan(1);

        archiveChanges();
        apply(withChildren("d", 40, 11, 3));
        apply(withChildren("e", 50, 2, 15));

        final PathwayAsAt after = asAt(asAtMs);
        assertThat(nodePaths(after))
                .as("the same model, assembled from the bucket and the shard together")
                .isEqualTo(nodePaths(before));
        assertThat(changeCounts(after))
                .as("how busy each node has been with change, which is its size")
                .isEqualTo(changeCounts(before));
        assertThat(after.getUsage())
                .as("how much each node had been used, which is the link widths and the colours")
                .isEqualTo(before.getUsage());
    }

    @Test
    void aChangeMadeAfterArchivingIsNumberedPastTheArchivedOnes() throws IOException {
        // Numbering used to come from the last change row still in the shard. Once the narrowing
        // takes them all away that is nothing, so the next change started at one again and collided
        // with the archived rows it would later be read beside.
        apply(trace("a", 10));
        apply(trace("b", 20));
        apply(trace("c", 30));
        final long highestArchived = liveChanges().stream()
                .mapToLong(PathwayMutation::getSequence)
                .max()
                .orElseThrow();

        archiveChanges();
        assertThat(liveChanges()).isEmpty();
        apply(trace("d", 40));

        assertThat(liveChanges().stream().mapToLong(PathwayMutation::getSequence).min().orElseThrow())
                .as("the history carries on from where it got to, not from what is left here")
                .isGreaterThan(highestArchived);
    }

    @Test
    void aChangePickedOutOfTheListIsStillFoundOnceItHasMovedToABucket() throws IOException {
        // The table lists changes from the buckets as well as from the shard, so a row can be picked
        // whose change the narrowing has already taken away. Winding back to it has to find it where
        // it now lives. Where it does not, every change still in the shard counts as later than the
        // one asked for and comes off the model, which leaves a drawing with nothing on it.
        apply(trace("a", 10));
        apply(trace("b", 20));
        apply(trace("c", 30));
        final long asAtMs = secondOfTheAppliedTimes();
        final Long sequence = ShardedPathwayReader.lastChangeBy(liveChanges(), asAtMs);
        final PathwayAsAt before =
                reader.fetchPathwayAsAt(doc, OPERATION, range(asAtMs), sequence).orElseThrow();

        archiveChanges();

        final PathwayAsAt after =
                reader.fetchPathwayAsAt(doc, OPERATION, range(asAtMs), sequence).orElseThrow();
        assertThat(nodePaths(after))
                .as("the same model, wound back through changes read out of the bucket")
                .isEqualTo(nodePaths(before));
        assertThat(changeCounts(after))
                .as("and how busy each node was by then, which is how it is sized and coloured")
                .isEqualTo(changeCounts(before));
    }

    @Test
    void theModelAsItStandsIsAnsweredWithoutOpeningABucket() throws IOException {
        apply(trace("a", 10));
        final Object asItStands = durationOf(asAt(null));

        archiveChanges();

        assertThat(durationOf(asAt(null)))
                .as("no wind-back, so nothing has to be found")
                .isEqualTo(asItStands);
    }

    @Test
    void theChangesListReadsTheBucketsToo() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));
        apply(trace("c", 30));
        final ChangeRowPage before = changesListed();
        assertThat(changes(before)).isNotEmpty();

        archiveChanges();

        final ChangeRowPage after = changesListed();
        assertThat(changes(after).stream().map(PathwayMutation::getSequence))
                .as("every change is still listed once, from wherever it now lives")
                .containsExactlyElementsOf(changes(before).stream()
                        .map(PathwayMutation::getSequence)
                        .toList());
        assertThat(after.getPageResponse().getTotal())
                .as("and the total counts the joined list, not the live shard")
                .isEqualTo(before.getPageResponse().getTotal());
    }

    @Test
    void aChangeInBothPlacesIsListedOnce() throws IOException {
        // What a narrowing interrupted between storing and dropping leaves behind. The rows go to
        // the bucket and stay in the shard.
        apply(trace("a", 10));
        apply(trace("b", 20));
        final long total = changesListed().getPageResponse().getTotal();

        archiveToBucketWithoutDropping();

        assertThat(changesListed().getPageResponse().getTotal()).isEqualTo(total);
    }

    @Test
    void aConstraintDeletedOnItsOwnIsListed() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        final PathNode commit = childOf(asAt(null), "Commit");
        final String constraint = commit.getConstraints().keySet().iterator().next();

        deleteConstraint(commit.getUuid(), constraint);

        assertThat(listed(MutationType.CONSTRAINT_REMOVED))
                .extracting(PathwayMutation::getConstraint)
                .containsExactly(constraint);
    }

    @Test
    void aNodeRemovalIsListedWithARowForEachConstraintItHeld() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        final PathNode commit = childOf(asAt(null), "Commit");
        final String constraint = commit.getConstraints().keySet().iterator().next();
        deleteConstraint(commit.getUuid(), constraint);
        final PathNode fetch = childOf(asAt(null), "Fetch");

        removeNode(fetch.getUuid());

        assertThat(listed(MutationType.NODE_REMOVED)).hasSize(1);
        final List<String> expected = new ArrayList<>(List.of(constraint));
        expected.addAll(fetch.getConstraints().keySet());
        assertThat(listed(MutationType.CONSTRAINT_REMOVED))
                .as("the one deleted on its own, then one for each constraint the removed node held")
                .extracting(PathwayMutation::getConstraint)
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void aConstraintEditIsListed() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        final PathNode commit = childOf(asAt(null), "Commit");
        final Constraint before = commit.getConstraints().values().iterator().next();

        shardStore.withShard(doc, shard(), localDir -> service().editConstraintInModel(localDir, doc.getUuid(),
                OPERATION, keyBytes(), commit.getUuid(), before,
                before.copy().optional(!before.isOptional()).build()));

        assertThat(listed(MutationType.CONSTRAINT_OPTIONAL_EDITED))
                .extracting(PathwayMutation::getConstraint)
                .containsExactly(before.getName());
    }

    private List<PathwayMutation> listed(final MutationType type) {
        return changes(changesListed()).stream()
                .filter(m -> type.equals(m.getType()))
                .toList();
    }

    private static PathNode childOf(final PathwayAsAt asAt, final String name) {
        return asAt.getPathway().getRoot().getChildren().stream()
                .filter(node -> name.equals(node.getName()))
                .findFirst()
                .orElseThrow();
    }

    private void deleteConstraint(final String uuid, final String constraint) throws IOException {
        shardStore.withShard(doc, shard(), localDir -> service().removeConstraintsFromModel(
                localDir, doc.getUuid(), OPERATION, keyBytes(), uuid, List.of(constraint)));
    }

    private void removeNode(final String uuid) throws IOException {
        shardStore.withShard(doc, shard(), localDir ->
                service().removeFromModel(localDir, doc.getUuid(), OPERATION, keyBytes(), uuid));
    }

    private PathwaysService service() {
        final PathwaysStore store = mock(PathwaysStore.class);
        when(store.readDocument(any())).thenReturn(doc);
        final PathwaySerde serde = new PathwaySerde(BYTE_BUFFER_FACTORY);
        return new PathwaysService(reader, store, null, null, BYTE_BUFFERS, new MutationLog(BYTE_BUFFERS, serde),
                new ViolationLog(BYTE_BUFFERS, serde), serde, null);
    }

    @Test
    void onlyTheWeeksTheRangeTouchesAreOpened() {
        assertThat(ShardedPathwayReader.covers("week-2026-11-09",
                Instant.parse("2026-11-10T00:00:00Z").toEpochMilli(),
                Instant.parse("2026-11-11T00:00:00Z").toEpochMilli()))
                .as("a range inside the week")
                .isTrue();
        assertThat(ShardedPathwayReader.covers("week-2026-11-02",
                Instant.parse("2026-11-10T00:00:00Z").toEpochMilli(),
                Instant.parse("2026-11-11T00:00:00Z").toEpochMilli()))
                .as("the week before it is not touched")
                .isFalse();
        assertThat(ShardedPathwayReader.covers("week-2026-11-02",
                Instant.parse("2026-11-01T00:00:00Z").toEpochMilli(),
                Instant.parse("2026-11-12T00:00:00Z").toEpochMilli()))
                .as("a span crossing a Monday takes both weeks")
                .isTrue();
        assertThat(ShardedPathwayReader.covers("not-a-week",
                0L, 1L))
                .as("a label nothing can read is opened rather than skipped")
                .isTrue();
    }

    @Test
    void theDayRecordsTheWindowHasPassedGoToTheBucketToo() throws IOException {
        // The narrowing hands over day records as the bytes it read off the live shard, not as
        // records, and the bucket has to read them back to fold them in. Driven through the real
        // narrowing rather than by handing the archiver a record, because that reading is the step
        // nothing else exercises.
        apply(trace("a", 10));

        narrow(bucketArchiver.forShard(doc, shard()));

        final DayRecord record = onlyDayRecordIn(todaysWeek());
        assertThat(record.nodes().keySet())
                .as("what that day was given, read back out of the bucket")
                .contains(List.of(OPERATION));
    }

    @Test
    void aDayHandedOverAgainAfterAFailedPassIsCountedOnce() throws IOException {
        // The bucket is published as soon as the archiver returns; the shard only at the end of the pass.
        apply(trace("a", 10));
        final DayRecord handedOver = onlyDayRecordOnShard();
        final PathwayNarrower.ExpiredArchiver archiver = bucketArchiver.forShard(doc, shard());

        assertThatThrownBy(() -> narrow((dateLabel, dayRecords, logRows, violationRows) -> {
            archiver.archive(dateLabel, dayRecords, logRows, violationRows);
            throw new IllegalStateException("Lost the shard after the bucket was published");
        })).hasMessageContaining("Lost the shard");
        narrow(archiver);

        assertThat(counts(onlyDayRecordIn(todaysWeek())))
                .as("the retry adds nothing to what the failed pass already put in the bucket")
                .isEqualTo(counts(handedOver));
    }

    @Test
    void aDifferentRecordForADayAlreadyInTheBucketIsAdded() throws IOException {
        // What a lengthened window does: a day already in a bucket gets a fresh record on the shard.
        apply(trace("a", 10));
        final DayRecord first = onlyDayRecordOnShard();
        narrow(bucketArchiver.forShard(doc, shard()));
        apply(trace("b", 20));
        final DayRecord second = onlyDayRecordOnShard();
        narrow(bucketArchiver.forShard(doc, shard()));

        assertThat(counts(onlyDayRecordIn(todaysWeek())))
                .as("both records' counts are kept")
                .isEqualTo(counts(DayRecord.merge(first, second)));
    }

    @Test
    void aSeparateTraceOfTheSameShapeForADayAlreadyInTheBucketIsAdded() throws IOException {
        apply(trace("a", 10));
        final DayRecord first = onlyDayRecordOnShard();
        narrow(bucketArchiver.forShard(doc, shard()));
        apply(trace("c", 10));
        final DayRecord second = onlyDayRecordOnShard();
        assertThat(counts(second))
                .as("the two traces give the same account of the day")
                .isEqualTo(counts(first));

        narrow(bucketArchiver.forShard(doc, shard()));

        assertThat(counts(onlyDayRecordIn(todaysWeek())))
                .as("a separate trace of the same shape is still added")
                .isEqualTo(counts(DayRecord.merge(first, second)));
    }

    @Test
    void anOldTraceFoldedIntoAHandedOverDayIsAdded() throws IOException {
        apply(trace("a", 10));
        final DayRecord handedOver = onlyDayRecordOnShard();
        narrow(bucketArchiver.forShard(doc, shard()));

        bucketArchiver.archive(doc, shard(), todaysWeek(),
                Map.of(TraceProcessor.DayOfPathway.of(keyBytes(), today()), handedOver));

        assertThat(counts(onlyDayRecordIn(todaysWeek())))
                .as("the old-trace route is not checked against what the shard handed over")
                .isEqualTo(counts(DayRecord.merge(handedOver, handedOver)));
    }

    @Test
    void deletingAPathwayForgetsWhichOfItsDaysABucketTook() throws IOException {
        apply(trace("a", 10));
        narrow(bucketArchiver.forShard(doc, shard()));
        assertThat(archivedDaysIn(todaysWeek()))
                .as("the premise: the bucket remembers the day it took")
                .isEqualTo(1);

        deletePathway();

        assertThat(archivedDaysIn(todaysWeek())).isZero();
    }

    @Test
    void aTraceALockRefusesLeavesViolationsThatDeletingThePathwayRemoves() throws IOException {
        apply(trace("a", 10));
        doc = doc.copy().locks(PathwayLocks.builder().allowConstraintMutation(false).build()).build();
        apply(trace("b", 900));

        assertThat(violations())
                .as("the widening the lock refused is kept")
                .isNotEmpty()
                .allSatisfy(v -> assertThat(v.getDeniedLock()).isEqualTo(DeniedLock.CONSTRAINT_MUTATION));

        deletePathway();

        assertThat(violations()).isEmpty();
    }

    @Test
    void aViolationTheWindowHasPassedMovesToItsWeekAndIsStillListed() throws IOException {
        refuseAWidening();
        final List<PathwayViolation> before = violations();
        assertThat(before).as("the premise: the lock refused something").isNotEmpty();

        narrow(bucketArchiver.forShard(doc, shard()));

        assertThat(liveViolations()).as("the live shard no longer holds them").isEmpty();
        assertThat(violationsIn(todaysWeek()))
                .extracting(PathwayViolation::getNumber)
                .containsExactlyInAnyOrderElementsOf(before.stream().map(PathwayViolation::getNumber).toList());
        final long refusedAt = before.get(0).getTime().toEpochMillis();
        assertThat(violations(new TimeRange("Test", iso(refusedAt), iso(refusedAt)), null, null).getValues())
                .as("a range holding the refusal reads it out of the bucket")
                .extracting(PathwayViolation::getNumber)
                .containsExactlyInAnyOrderElementsOf(before.stream().map(PathwayViolation::getNumber).toList());
    }

    @Test
    void aViolationAfterArchivingIsNumberedPastTheArchivedOnes() throws IOException {
        refuseAWidening();
        final long highestArchived = violations().stream()
                .mapToLong(PathwayViolation::getNumber)
                .max()
                .orElseThrow();

        narrow(bucketArchiver.forShard(doc, shard()));
        assertThat(liveViolations()).isEmpty();
        apply(trace("c", 1900));

        assertThat(liveViolations())
                .as("the premise: the later trace was refused too")
                .isNotEmpty()
                .allSatisfy(v -> assertThat(v.getNumber()).isGreaterThan(highestArchived));
    }

    @Test
    void aViolationInBothTheBucketAndTheShardIsListedOnce() throws IOException {
        refuseAWidening();
        final List<PathwayViolation> before = violations();
        final PathwayNarrower.ExpiredArchiver archiver = bucketArchiver.forShard(doc, shard());

        assertThatThrownBy(() -> narrow((dateLabel, dayRecords, logRows, violationRows) -> {
            archiver.archive(dateLabel, dayRecords, logRows, violationRows);
            throw new IllegalStateException("Lost the shard after the bucket was published");
        })).hasMessageContaining("Lost the shard");
        assertThat(violationsIn(todaysWeek())).as("the premise: the bucket took them").isNotEmpty();
        assertThat(liveViolations()).as("the premise: and the shard still has them").isNotEmpty();

        assertThat(violations())
                .extracting(PathwayViolation::getNumber)
                .containsExactlyInAnyOrderElementsOf(before.stream().map(PathwayViolation::getNumber).toList());
    }

    @Test
    void deletingAPathwayRemovesItsArchivedViolations() throws IOException {
        refuseAWidening();
        narrow(bucketArchiver.forShard(doc, shard()));
        assertThat(violationsIn(todaysWeek())).as("the premise: the bucket holds them").isNotEmpty();

        deletePathway();

        assertThat(violationsIn(todaysWeek())).isEmpty();
        assertThat(violations()).isEmpty();
    }

    private void refuseAWidening() throws IOException {
        apply(trace("a", 10));
        doc = doc.copy().locks(PathwayLocks.builder().allowConstraintMutation(false).build()).build();
        apply(trace("b", 900));
    }

    private List<PathwayViolation> liveViolations() throws IOException {
        return shardStore.readShard(doc, shard(), db -> violationLog.read(db.getViolations(), keyBytes()))
                .orElseThrow();
    }

    private List<PathwayViolation> violationsIn(final String week) throws IOException {
        return shardStore.readBucket(doc, shard(), week, db -> violationLog.read(db.getViolations(), keyBytes()))
                .orElseThrow();
    }

    @Test
    void aTraceRefusedAPathwayLeavesNoViolations() throws IOException {
        doc = doc.copy().locks(PathwayLocks.builder().allowNodeDiscovery(false).build()).build();
        apply(trace("a", 10));

        assertThat(violations()).isEmpty();
    }

    @Test
    void aTraceRefusedAPathwayWithOnlyANameLeavesNoViolations() throws IOException {
        apply(trace("a", 10), today() + 1);
        assertThat(Pathway.hasModel(reader.fetchPathway(doc, OPERATION).orElseThrow()))
                .as("the premise: a trace from before the window leaves a row holding only the name")
                .isFalse();

        doc = doc.copy().locks(PathwayLocks.builder().allowNodeDiscovery(false).build()).build();
        apply(trace("b", 10));

        assertThat(violations()).isEmpty();
        assertThat(Pathway.hasModel(reader.fetchPathway(doc, OPERATION).orElseThrow())).isFalse();
    }

    @Test
    void aViolationOutsideTheRangeIsNotListed() throws IOException {
        apply(trace("a", 10));
        doc = doc.copy().locks(PathwayLocks.builder().allowConstraintMutation(false).build()).build();
        apply(trace("b", 900));
        final long refusedAt = violations().get(0).getTime().toEpochMillis();

        assertThat(violations(range(refusedAt - 1), null, null).getValues())
                .as("a range ending before the refusal")
                .isEmpty();
        assertThat(violations(new TimeRange("Test", iso(refusedAt), iso(refusedAt)), null, null).getValues())
                .as("a range holding the refusal")
                .isNotEmpty();
    }

    @Test
    void aViolationOutsideTheRangeStaysOutOfTheBars() throws IOException {
        apply(trace("a", 10));
        doc = doc.copy().locks(PathwayLocks.builder().allowConstraintMutation(false).build()).build();
        apply(trace("b", 900));
        final long firstRefusedAt = violations().get(0).getTime().toEpochMillis();
        waitPast(firstRefusedAt);
        apply(trace("c", 1900));
        final String end = iso(System.currentTimeMillis() + DAY_MS);
        assertThat(height(violations(new TimeRange("Test", null, end), null, null)))
                .as("the premise: both refused traces are counted when the range holds them")
                .isEqualTo(2L);

        final PathwayViolationResultPage later =
                violations(new TimeRange("Test", iso(firstRefusedAt + 1), end), null, null);

        assertThat(height(later)).isEqualTo(1L);
        assertThat(later.getBars().get(0).getFromMs()).isGreaterThan(firstRefusedAt);
    }

    @Test
    void noViolationsGiveAnEmptyPageWithNoBars() throws IOException {
        apply(trace("a", 10));

        final PathwayViolationResultPage page = violations(null, null, null);

        assertThat(page.getValues()).isEmpty();
        assertThat(page.getPageResponse().getTotal()).isZero();
        assertThat(page.getBars()).isEmpty();
        assertThat(page.getUpTo()).as("no violation has been numbered yet").isZero();
    }

    @Test
    void aNodeFilterListsOnlyThatNodesViolations() throws IOException {
        refuseOnFetchThenOnCommitAndAChild();
        final String fetch = childOf(asAt(null), "Fetch").getUuid();

        assertThat(violations())
                .as("with no node, the refused child is listed")
                .anySatisfy(v -> {
                    assertThat(v.getNodeUuid()).isNull();
                    assertThat(v.getAttemptedType()).isEqualTo(MutationType.NODE_ADDED);
                });
        assertThat(violations(null, fetch, null).getValues())
                .isNotEmpty()
                .allSatisfy(v -> assertThat(v.getNodeUuid()).isEqualTo(fetch));
    }

    @Test
    void violationsPastUpToAreLeftOut() throws IOException {
        apply(trace("a", 10));
        doc = doc.copy().locks(PathwayLocks.builder().allowConstraintMutation(false).build()).build();
        apply(trace("b", 900));
        final PathwayViolationResultPage first = violations(null, null, null);
        apply(trace("c", 1900));
        assertThat(violations(null, null, null).getPageResponse().getTotal())
                .as("the premise: the later trace was refused too")
                .isGreaterThan(first.getPageResponse().getTotal());

        final PathwayViolationResultPage upToFirst = violations(null, null, first.getUpTo());

        assertThat(upToFirst.getUpTo()).isEqualTo(first.getUpTo());
        assertThat(upToFirst.getPageResponse().getTotal()).isEqualTo(first.getPageResponse().getTotal());
        assertThat(upToFirst.getValues()).isEqualTo(first.getValues());
    }

    @Test
    void violationBarsCountTracesAndANodeFilterMovesOnlyTheirHeights() throws IOException {
        refuseOnFetchThenOnCommitAndAChild();
        final String commit = childOf(asAt(null), "Commit").getUuid();
        final TimeRange range = range(System.currentTimeMillis() + DAY_MS);

        final PathwayViolationResultPage all = violations(range, null, null);
        final PathwayViolationResultPage onCommit = violations(range, commit, null);
        assertThat(all.getPageResponse().getTotal())
                .as("the premise: a trace can leave more than one violation")
                .isGreaterThan(traces(all));
        assertThat(traces(onCommit))
                .as("the premise: not every refused trace touched Commit")
                .isLessThan(traces(all));
        assertThat(earliest(onCommit))
                .as("the premise: the filter takes out the oldest violation, which places the first bar")
                .isGreaterThan(earliest(all));

        assertThat(height(all)).isEqualTo(traces(all));
        assertThat(height(onCommit)).isEqualTo(traces(onCommit));
        assertThat(onCommit.getBars())
                .extracting(bar -> bar.getFromMs() + "-" + bar.getToMs())
                .containsExactlyElementsOf(all.getBars().stream()
                        .map(bar -> bar.getFromMs() + "-" + bar.getToMs())
                        .toList());
    }

    private void refuseOnFetchThenOnCommitAndAChild() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        doc = doc.copy().locks(PathwayLocks.builder()
                .allowConstraintMutation(false)
                .allowNodeDiscovery(false)
                .build()).build();
        apply(withChildren("b", 20, 9, 7));
        waitPast(System.currentTimeMillis());
        final Map<String, Integer> withPush = new LinkedHashMap<>();
        withPush.put("Fetch", 5);
        withPush.put("Commit", 20);
        withPush.put("Push", 3);
        apply(withChildren("c", 10, withPush));
    }

    private static long traces(final PathwayViolationResultPage page) {
        return page.getValues().stream().map(PathwayViolation::getTraceId).distinct().count();
    }

    private static long earliest(final PathwayViolationResultPage page) {
        return page.getValues().stream().mapToLong(v -> v.getTime().toEpochMillis()).min().orElseThrow();
    }

    // Bars are placed in whole milliseconds, so two traces only land apart once the clock has moved on.
    private static void waitPast(final long millis) {
        while (System.currentTimeMillis() <= millis) {
            Thread.onSpinWait();
        }
    }

    private static long height(final PathwayViolationResultPage page) {
        return page.getBars().stream().mapToLong(HistoryBar::getCount).sum();
    }

    private static String iso(final long millis) {
        return Instant.ofEpochMilli(millis).toString();
    }

    private List<PathwayViolation> violations() {
        return violations(null, null, null).getValues();
    }

    private PathwayViolationResultPage violations(final TimeRange timeRange, final String node, final Long upTo) {
        return reader.findViolations(doc, new FindPathwayViolationCriteria(new PageRequest(0, 100), List.of(),
                doc.asDocRef(), OPERATION, timeRange, node, upTo));
    }

    private void deletePathway() {
        final SecurityContext securityContext = mock(SecurityContext.class);
        when(securityContext.hasDocumentPermission(any(), any())).thenReturn(true);
        final ClusterLockService lockService = mock(ClusterLockService.class);
        doAnswer(invocation -> {
            invocation.<Runnable>getArgument(1).run();
            return null;
        }).when(lockService).lock(any(), any(Runnable.class));
        final PathwaysStore store = mock(PathwaysStore.class);
        when(store.readDocument(any())).thenReturn(doc);
        final PathwaySerde serde = new PathwaySerde(BYTE_BUFFER_FACTORY);
        new PathwaysService(reader, store, shardStore, lockService, BYTE_BUFFERS, mutationLog,
                new ViolationLog(BYTE_BUFFERS, serde), serde, securityContext)
                .deletePathway(new DeletePathway(doc.asDocRef(), OPERATION));
    }

    @Test
    void changeSetsAreTheStoredSetsNewestFirst() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));
        apply(trace("c", 30));
        final Map<Long, List<Long>> stored = storedSets();
        assertThat(stored).hasSize(3);

        final ChangeSetPage page = sets(null, null, false, List.of());

        assertThat(page.getValues()).extracting(ChangeSet::getFirstSequence)
                .containsExactlyElementsOf(stored.keySet());
        for (final ChangeSet set : page.getValues()) {
            final List<Long> sequences = stored.get(set.getFirstSequence());
            assertThat(set.getKind()).isEqualTo(ChangeSet.Kind.CHANGES);
            assertThat(set.getLastSequence()).isEqualTo(sequences.get(sequences.size() - 1));
            assertThat(set.getCount()).isEqualTo(sequences.size());
        }
        assertThat(page.getValues()).extracting(ChangeSet::getRow).containsExactly(0L, 1L, 2L);
        assertThat(page.getTotalRows()).isEqualTo(3L);
        assertThat(page.getPageResponse().getTotal()).isEqualTo(3L);
        assertThat(page.getPageResponse().getOffset()).isEqualTo(0L);
        assertThat(page.getBars()).isNotEmpty();
    }

    @Test
    void anOpenSetPushesTheRowsBelowItDown() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));
        apply(trace("c", 30));
        final List<ChangeSet> closed = sets(null, null, false, List.of()).getValues();
        final ChangeSet middle = closed.get(1);

        final ChangeSetPage page = sets(null, null, false, List.of(middle.getFirstSequence()));

        assertThat(page.getValues()).extracting(ChangeSet::getRow)
                .containsExactly(0L, 1L, 2L + middle.getCount());
        assertThat(page.getTotalRows()).isEqualTo(3L + middle.getCount());
    }

    @Test
    void openAllLeavesTheNamedSetsShut() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));
        apply(trace("c", 30));
        final List<ChangeSet> closed = sets(null, null, false, List.of()).getValues();
        final ChangeSet newest = closed.get(0);
        final ChangeSet middle = closed.get(1);
        final ChangeSet oldest = closed.get(2);

        final ChangeSetPage page = sets(null, null, true, List.of(middle.getFirstSequence()));

        assertThat(page.getValues()).extracting(ChangeSet::getRow)
                .containsExactly(0L, 1L + newest.getCount(), 2L + newest.getCount());
        assertThat(page.getTotalRows()).isEqualTo(3L + newest.getCount() + oldest.getCount());
    }

    @Test
    void aNodeFilterKeepsOnlyTheSetsAndChangesTouchingIt() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        apply(withChildren("b", 20, 9, 4));
        apply(withChildren("c", 30, 6, 12));
        final String commit = childOf(asAt(null), "Commit").getUuid();
        final Map<Long, Long> touching = new LinkedHashMap<>();
        storedSetChanges().forEach(change -> {
            if (commit.equals(change.change().getNodeUuid())) {
                touching.merge(change.set(), 1L, Long::sum);
            }
        });

        final List<ChangeSet> sets = sets(commit, null, true, List.of()).getValues();

        assertThat(sets).extracting(ChangeSet::getFirstSequence)
                .containsExactlyInAnyOrderElementsOf(touching.keySet());
        sets.forEach(set -> assertThat((long) set.getCount()).isEqualTo(touching.get(set.getFirstSequence())));
        final ChangeRowPage rows = rows(commit, true, List.of(), 0, 1000);
        assertThat(rows.getValues())
                .filteredOn(row -> row.getChange() != null)
                .allSatisfy(row -> assertThat(row.getChange().getNodeUuid()).isEqualTo(commit));
    }

    @Test
    void changesPastUpToAreLeftOut() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));
        final long highest = sets(null, null, false, List.of()).getUpTo();
        apply(trace("c", 30));

        final ChangeSetPage pinned = sets(null, highest, false, List.of());

        assertThat(pinned.getValues()).hasSize(2);
        assertThat(pinned.getValues())
                .allSatisfy(set -> assertThat(set.getLastSequence()).isLessThanOrEqualTo(highest));
        assertThat(pinned.getUpTo()).isEqualTo(highest);
        assertThat(sets(null, null, false, List.of()).getUpTo()).isGreaterThan(highest);
    }

    @Test
    void theUpToAskedForIsTheOneReportedBack() throws IOException {
        apply(trace("a", 10));
        final long beyond = sets(null, null, false, List.of()).getUpTo() + 50;

        assertThat(sets(null, beyond, false, List.of()).getUpTo())
                .as("sent back as it came, so a later change within it is not hidden by asking again")
                .isEqualTo(beyond);
        assertThat(rows(null, true, List.of(), 0, 10, beyond).getUpTo()).isEqualTo(beyond);
    }

    @Test
    void aWindowReachingPastTheEndStopsAtTheEnd() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));

        final ChangeSetPage page = around(null, null, Integer.MAX_VALUE, Integer.MAX_VALUE);

        assertThat(page.getValues()).hasSize(2);
        assertThat(around(null, null, -5, -5).getValues()).hasSize(1);
    }

    @Test
    void aPageOfRowsCanStartPartWayThroughASet() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        apply(withChildren("b", 20, 9, 4));
        final List<ChangeRow> all = rows(null, true, List.of(), 0, 1000).getValues();
        final ChangeSet newest = all.get(0).getSet();
        assertThat(newest.getCount()).as("the fixture needs a set with more than one change").isGreaterThan(1);

        final ChangeRowPage page = rows(null, true, List.of(), 2, 3);

        assertThat(page.getValues()).hasSize(3);
        assertThat(page.getPageResponse().getOffset()).isEqualTo(2L);
        assertThat(page.getPageResponse().getTotal()).isEqualTo((long) all.size());
        assertThat(page.getValues().get(0).getSet().getFirstSequence()).isEqualTo(newest.getFirstSequence());
        assertThat(page.getValues().get(0).getChange()).isNotNull();
        for (int i = 0; i < 3; i++) {
            assertThat(page.getValues().get(i).getSet().getFirstSequence())
                    .isEqualTo(all.get(2 + i).getSet().getFirstSequence());
            assertThat(page.getValues().get(i).getChange()).isEqualTo(all.get(2 + i).getChange());
        }
        final List<Long> underNewest = all.stream()
                .filter(row -> row.getChange() != null
                               && newest.getFirstSequence().equals(row.getSet().getFirstSequence()))
                .map(row -> ((PathwayMutation) row.getChange()).getSequence())
                .toList();
        assertThat(underNewest).as("a set's changes are listed newest first")
                .isSortedAccordingTo(Comparator.reverseOrder());
    }

    @Test
    void theWindowIsCentredOnTheSetOrTimeAskedFor() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));
        apply(trace("c", 30));
        apply(trace("d", 40));
        final List<ChangeSet> all = sets(null, null, false, List.of()).getValues();

        final ChangeSetPage aroundSet = around(all.get(2).getFirstSequence(), null, 1, 1);
        assertThat(aroundSet.getValues()).extracting(ChangeSet::getFirstSequence)
                .containsExactly(all.get(1).getFirstSequence(), all.get(2).getFirstSequence(),
                        all.get(3).getFirstSequence());
        assertThat(aroundSet.getPageResponse().getOffset()).isEqualTo(1L);
        assertThat(aroundSet.getPageResponse().getTotal()).isEqualTo(4L);

        assertThat(around(-1L, null, 0, 1).getValues()).extracting(ChangeSet::getFirstSequence)
                .as("a set not in the list centres on the newest")
                .containsExactly(all.get(0).getFirstSequence(), all.get(1).getFirstSequence());

        final long earliest = all.stream().mapToLong(set -> set.getTime().toEpochMillis()).min().orElseThrow();
        final ChangeSet centre = around(null, 0L, 0, 0).getValues().get(0);
        assertThat(centre.getTime().toEpochMillis()).as("the set nearest the time asked for").isEqualTo(earliest);
    }

    @Test
    void onlyTheFirstSetIsCreating() throws IOException {
        apply(trace("a", 10));
        apply(trace("b", 20));

        assertThat(sets(null, null, false, List.of()).getValues())
                .extracting(ChangeSet::isCreating)
                .containsExactly(false, true);
    }

    @Test
    void aChangePickedNamesWhatItsSetChanged() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        apply(withChildren("b", 20, 9, 4));
        final List<ChangeSet> sets = sets(null, null, false, List.of()).getValues();
        final ChangeSet second = sets.get(0);
        final ChangeSet creating = sets.get(1);

        final PathwayAsAt picked = reader.fetchPathwayAsAt(doc, OPERATION, null,
                second.getFirstSequence()).orElseThrow();

        assertThat(picked.getSetChanges())
                .as("b ran longer at the root and in Fetch, and shorter in Commit, than a did")
                .extracting(node -> node.getNodePath() + " " + node.getConstraints())
                .containsExactly(
                        "[" + OPERATION + "] [duration]",
                        "[" + OPERATION + ", Commit] [duration]",
                        "[" + OPERATION + ", Fetch] [duration]");
        assertThat(reader.fetchPathwayAsAt(doc, OPERATION, null, creating.getLastSequence())
                .orElseThrow().getSetChanges())
                .as("nothing for the set that created the pathway")
                .isEmpty();
        assertThat(asAt(null).getSetChanges()).as("nothing where no change was picked").isEmpty();
    }

    @Test
    void theFetchedPathwayCarriesNoPathsConstraintsOrChangeFigures() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        apply(withChildren("b", 20, 9, 4));
        final long picked = sets(null, null, false, List.of()).getValues().get(1).getLastSequence();

        final PathwayAsAt current = service().fetchPathway(new FetchPathwayRequest(doc.asDocRef(), OPERATION));
        final PathwayAsAt atChange = service().fetchPathway(
                FetchPathwayRequest.atChange(doc.asDocRef(), OPERATION, null, picked));
        assertThat(atChange.getLayout()).as("a pathway at a picked change is laid out from a tree").isNotNull();

        assertOutlined(nodesOf(current.getPathway().getRoot()));
        assertOutlined(nodesOf(atChange.getPathway().getRoot()));
        assertOutlined(nodesOf(atChange.getLayout()));
        if (current.getLayout() != null) {
            assertOutlined(nodesOf(current.getLayout()));
        }
    }

    private static void assertOutlined(final List<PathNode> nodes) {
        assertThat(nodes)
                .as("every node is sent without its path, constraints or change figures")
                .hasSizeGreaterThan(1)
                .allSatisfy(node -> {
                    assertThat(node.getNodePath()).isNull();
                    assertThat(node.getConstraints()).isNull();
                    assertThat(node.getTimesChanged()).isZero();
                    assertThat(node.getLastChangedTime()).isNull();
                });
    }

    @Test
    void theConstraintsFetchedAreThoseOfTheModelAsItStands() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        apply(withChildren("b", 20, 9, 4));

        assertSameConstraints(new FetchPathwayRequest(doc.asDocRef(), OPERATION));
    }

    @Test
    void theConstraintsFetchedAreThoseOfTheModelAtAPickedChange() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        apply(withChildren("b", 20, 9, 4));
        final long picked = sets(null, null, false, List.of()).getValues().get(1).getLastSequence();
        final FetchPathwayRequest request = FetchPathwayRequest.atChange(doc.asDocRef(), OPERATION, null, picked);
        assertThat(full(request).getPathway().getRoot().getConstraints())
                .as("the fixture only says something if the model was different then")
                .isNotEqualTo(asAt(null).getPathway().getRoot().getConstraints());

        assertSameConstraints(request);
    }

    @Test
    void theConstraintsFetchedAtAChangeInABucketAreThoseOfTheModelThen() throws IOException {
        apply(withChildren("a", 10, 5, 7));
        apply(withChildren("b", 20, 9, 4));
        apply(withChildren("c", 30, 6, 12));
        final long asAtMs = secondOfTheAppliedTimes();
        final Long sequence = ShardedPathwayReader.lastChangeBy(liveChanges(), asAtMs);

        archiveChanges();

        assertThat(liveChanges()).as("the premise: the live shard no longer holds any of them").isEmpty();
        assertSameConstraints(FetchPathwayRequest.atChange(doc.asDocRef(), OPERATION, range(asAtMs), sequence));
    }

    @Test
    void noConstraintsAreFetchedForANodeTheModelDidNotHaveThen() throws IOException {
        apply(trace("a", 10));
        apply(withChildren("b", 20, 9, 4));
        final long creating = sets(null, null, false, List.of()).getValues().get(1).getLastSequence();
        final List<String> fetch = List.of(OPERATION, "Fetch");
        assertThat(service().fetchConstraints(new FetchConstraintsRequest(
                new FetchPathwayRequest(doc.asDocRef(), OPERATION), fetch)))
                .as("the premise: the model has the node now")
                .isNotEmpty();

        assertThat(service().fetchConstraints(new FetchConstraintsRequest(
                FetchPathwayRequest.atChange(doc.asDocRef(), OPERATION, null, creating), fetch)))
                .isNull();
    }

    private void assertSameConstraints(final FetchPathwayRequest request) {
        final List<PathNode> nodes = nodesOf(full(request).getPathway().getRoot());
        assertThat(nodes)
                .as("the fixture only says something with more than one node holding constraints")
                .filteredOn(node -> !NullSafe.map(node.getConstraints()).isEmpty())
                .hasSizeGreaterThan(1);
        for (final PathNode node : nodes) {
            assertThat(service().fetchConstraints(new FetchConstraintsRequest(request, node.getNodePath())))
                    .as("the constraints of %s", node.getNodePath())
                    .isEqualTo(NullSafe.map(node.getConstraints()));
        }
    }

    private PathwayAsAt full(final FetchPathwayRequest request) {
        return reader.fetchPathwayAsAt(doc, OPERATION, request.getTimeRange(), request.getToSequence())
                .orElseThrow();
    }

    private static List<PathNode> nodesOf(final PathNode node) {
        final List<PathNode> nodes = new ArrayList<>();
        nodes.add(node);
        NullSafe.list(node.getChildren()).forEach(child -> nodes.addAll(nodesOf(child)));
        return nodes;
    }

    private ChangeSetPage sets(final String node,
                               final Long upTo,
                               final boolean openAll,
                               final List<Long> openSets) {
        return reader.findChangeSets(doc, new FindChangeSetsRequest(null, OPERATION, null, node, upTo,
                openAll, openSets, List.of(), null, null, 0, 1000));
    }

    private ChangeSetPage around(final Long aroundSet, final Long aroundTime, final int before, final int after) {
        return reader.findChangeSets(doc, new FindChangeSetsRequest(null, OPERATION, null, null, null,
                false, List.of(), List.of(), aroundSet, aroundTime, before, after));
    }

    private ChangeRowPage rows(final String node,
                               final boolean openAll,
                               final List<Long> openSets,
                               final int offset,
                               final int length) {
        return rows(node, openAll, openSets, offset, length, null);
    }

    private ChangeRowPage rows(final String node,
                               final boolean openAll,
                               final List<Long> openSets,
                               final int offset,
                               final int length,
                               final Long upTo) {
        return reader.findChangeRows(doc, new FindChangeRowsRequest(null, OPERATION, null, node, upTo,
                openAll, openSets, List.of(), new PageRequest(offset, length)));
    }

    private Map<Long, List<Long>> storedSets() {
        final Map<Long, List<Long>> bySet = new TreeMap<>(Comparator.reverseOrder());
        storedSetChanges().forEach(change ->
                bySet.computeIfAbsent(change.set(), set -> new ArrayList<>()).add(change.sequence()));
        return bySet;
    }

    private List<MutationLog.SetChange> storedSetChanges() {
        final List<MutationLog.SetChange> found = new ArrayList<>();
        try {
            shardStore.readShard(doc, shard(), db -> {
                found.addAll(mutationLog.readSets(db.getMutations(), keyBytes()));
                return null;
            });
        } catch (final IOException e) {
            throw new RuntimeException(e);
        }
        return found;
    }

    // -----------------------------------------------------------------------
    // Fixture
    // -----------------------------------------------------------------------
    private DayRecord onlyDayRecordIn(final String week) throws IOException {
        return shardStore.readBucket(doc, shard(), week, TestReadingArchivedChanges::onlyDayRecord)
                .orElseThrow();
    }

    private DayRecord onlyDayRecordOnShard() throws IOException {
        return shardStore.readShard(doc, shard(), TestReadingArchivedChanges::onlyDayRecord).orElseThrow();
    }

    private static DayRecord onlyDayRecord(final PathwaysDb db) {
        final List<DayRecord> found = new ArrayList<>();
        db.getObservedValues().iterate((key, value) ->
                found.add(new PathwaySerde(BYTE_BUFFER_FACTORY).readObservedValues(value)));
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private void narrow(final PathwayNarrower.ExpiredArchiver archiver) throws IOException {
        final int tomorrow = (int) ((System.currentTimeMillis() + DAY_MS) / DAY_MS);
        final PathwayNarrower narrower = new PathwayNarrower(
                new PathwaySerde(BYTE_BUFFER_FACTORY), mutationLog, violationLog, BYTE_BUFFERS);
        shardStore.withShard(doc, shard(), localDir -> narrower.narrow(localDir, tomorrow, doc.getLocks(),
                (severity, message) -> {
                }, archiver));
    }

    private static int today() {
        return (int) (System.currentTimeMillis() / DAY_MS);
    }

    private static String todaysWeek() {
        return PathwayNarrower.weekOf(today());
    }

    private static Map<String, Long> counts(final DayRecord record) {
        final Map<String, Long> counts = new TreeMap<>();
        record.nodes().forEach((path, node) -> counts.put("node " + path, node.timesUsed()));
        final List<PathUse> paths = NullSafe.list(record.paths().getPaths());
        for (int i = 0; i < paths.size(); i++) {
            counts.put("path " + i, paths.get(i).getTimesUsed());
        }
        assertThat(counts.values())
                .as("the fixture only says something if there is something to count")
                .isNotEmpty()
                .allSatisfy(count -> assertThat(count).isPositive());
        return counts;
    }

    private int archivedDaysIn(final String week) throws IOException {
        final int[] found = {0};
        shardStore.readBucket(doc, shard(), week, db -> {
            db.getArchivedDays().iterate((key, value) -> found[0]++);
            return null;
        });
        return found[0];
    }


    private ChangeRowPage changesListed() {
        return rows(null, true, List.of(), 0, 1000);
    }

    private static List<PathwayMutation> changes(final ChangeRowPage page) {
        return page.getValues().stream()
                .map(ChangeRow::getChange)
                .filter(PathwayMutation.class::isInstance)
                .map(PathwayMutation.class::cast)
                .toList();
    }

    // The storing half of the narrowing without the dropping half.
    private void archiveToBucketWithoutDropping() throws IOException {
        final int tomorrow = (int) ((System.currentTimeMillis() + DAY_MS) / DAY_MS);
        final PathwayNarrower.ExpiredArchiver archiver = bucketArchiver.forShard(doc, shard());
        shardStore.withShard(doc, shard(), localDir -> {
            try (final PathwaysDb db = PathwaysDb.create(localDir, BYTE_BUFFERS, false);
                    final LmdbWriter writer = db.createWriter()) {
                mutationLog.expired(writer, db.getMutations(), keyBytes(), tomorrow,
                                PathwayNarrower::weekOf)
                        .toStore()
                        .forEach((week, rows) -> archiver.archive(week, List.of(), rows, List.of()));
                writer.commit();
            }
            return true;
        });
    }

    private PathwayAsAt asAt(final Long asAtMs) {
        return reader.fetchPathwayAsAt(doc, OPERATION, range(asAtMs), null).orElseThrow();
    }

    private static TimeRange range(final Long asAtMs) {
        return asAtMs == null
                ? null
                : new TimeRange("Test", null, Instant.ofEpochMilli(asAtMs).toString());
    }

    private static List<String> nodePaths(final PathwayAsAt asAt) {
        final List<String> paths = new ArrayList<>();
        collect(asAt.getPathway().getRoot(), paths);
        return paths;
    }

    private static void collect(final PathNode node, final List<String> paths) {
        if (node == null) {
            return;
        }
        paths.add(node.getName() + " " + node.getConstraints().keySet());
        NullSafe.list(node.getChildren()).forEach(child -> collect(child, paths));
    }

    private static Map<String, String> changeCounts(final PathwayAsAt asAt) {
        final Map<String, String> counts = new LinkedHashMap<>();
        asAt.getChanges().forEach((uuid, change) ->
                counts.put(uuid, change.getCount() + " at " + change.getLastUpdated()));
        return counts;
    }

    private static Object durationOf(final PathwayAsAt asAt) {
        return asAt.getPathway().getRoot().getConstraints().get("duration").getValue();
    }

    // The second distinct moment the learner took changes in. Picked rather than the first because
    // the first brings the pathway into being, and rather than the last because the last winds
    // nothing off.
    private long secondOfTheAppliedTimes() {
        final List<Long> times = liveChanges().stream()
                .map(change -> change.getTime().toEpochMillis())
                .distinct()
                .sorted()
                .toList();
        assertThat(times)
                .as("the fixture only says something if the changes landed at different times")
                .hasSizeGreaterThan(2);
        return times.get(1);
    }

    private List<PathwayMutation> liveChanges() {
        final List<PathwayMutation> found = new ArrayList<>();
        try {
            shardStore.readShard(doc, shard(), db -> {
                found.addAll(mutationLog.read(db.getMutations(), keyBytes()));
                return null;
            });
        } catch (final IOException e) {
            throw new RuntimeException(e);
        }
        return found;
    }

    // Hands every change row over to its week's bucket and drops it, which is what the narrowing does
    // to the rows the window has passed. The model itself is left alone: what the narrowing does to
    // that is a separate question, answered by its own tests.
    private void archiveChanges() throws IOException {
        final int tomorrow = (int) ((System.currentTimeMillis() + DAY_MS) / DAY_MS);
        final PathwayNarrower.ExpiredArchiver archiver = bucketArchiver.forShard(doc, shard());
        shardStore.withShard(doc, shard(), localDir -> {
            try (final PathwaysDb db = PathwaysDb.create(localDir, BYTE_BUFFERS, false);
                    final LmdbWriter writer = db.createWriter()) {
                final MutationLog.Expired expired = mutationLog.expired(
                        writer, db.getMutations(), keyBytes(), tomorrow, PathwayNarrower::weekOf);
                expired.toStore().forEach((week, rows) -> archiver.archive(week, List.of(), rows, List.of()));
                expired.toDrop().values()
                        .forEach(rows -> mutationLog.drop(writer, db.getMutations(), rows));
                writer.commit();
            }
            return true;
        });
    }

    private void apply(final Trace trace) throws IOException {
        apply(trace, TraceLoader.WITHIN_THE_WINDOW);
    }

    private void apply(final Trace trace, final int oldestDayInWindow) throws IOException {
        shardStore.withShard(doc, shard(), localDir -> {
            try (final PathwaysDb db = PathwaysDb.create(localDir, BYTE_BUFFERS, false);
                    final LmdbWriter writer = db.createWriter()) {
                final PathwaySerde serde = new PathwaySerde(BYTE_BUFFER_FACTORY);
                final TraceProcessor processor = new TraceProcessor(
                        new MutationLog(BYTE_BUFFERS, serde),
                        new ViolationLog(BYTE_BUFFERS, serde),
                        BYTE_BUFFERS,
                        serde,
                        new IgnoredAttributes(doc.getIgnoredAttributes()),
                        new IgnoredSpans(List.of()));
                processor.processTrace(writer, db, idBytes(trace), id -> Optional.of(trace), doc,
                        (severity, message) -> {
                        }, null, oldestDayInWindow);
                processor.writeObservedValues(writer, db);
                processor.writeNames(writer, db);
                writer.commit();
            }
            return true;
        });
    }

    private int shard() {
        return ShardKeyRouter.computeShardIndex(OPERATION, SHARD_COUNT);
    }

    private static byte[] keyBytes() {
        return OPERATION.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] idBytes(final Trace trace) {
        final byte[] bytes = new byte[16];
        final byte[] id = trace.getTraceId().getBytes(StandardCharsets.UTF_8);
        System.arraycopy(id, 0, bytes, 0, Math.min(id.length, 16));
        return bytes;
    }

    private static Span span(final String name,
                             final String spanId,
                             final String parentSpanId,
                             final long startNanos,
                             final int durationMillis) {
        return Span.builder()
                .name(name)
                .spanId(spanId)
                .parentSpanId(parentSpanId)
                .kind(SpanKind.SPAN_KIND_INTERNAL)
                .startTimeUnixNano(Long.toString(startNanos))
                .endTimeUnixNano(Long.toString(startNanos + NanoDuration.ofMillis(durationMillis).getNanos()))
                .build();
    }

    // A root running two children, so there is more than one node to size and more than one link to
    // draw. Each one's duration widens the model, which is the change a wind-back takes back off.
    private static Trace withChildren(final String id,
                                      final int rootMillis,
                                      final int firstMillis,
                                      final int secondMillis) {
        final Map<String, Integer> children = new LinkedHashMap<>();
        children.put("Fetch", firstMillis);
        children.put("Commit", secondMillis);
        return withChildren(id, rootMillis, children);
    }

    private static Trace withChildren(final String id,
                                      final int rootMillis,
                                      final Map<String, Integer> childMillis) {
        final long start = System.currentTimeMillis() * 1_000_000L;
        final String root = "r" + id;
        final List<Span> children = new ArrayList<>();
        childMillis.forEach((name, millis) -> children.add(span(name,
                name.substring(0, 1).toLowerCase(Locale.ROOT) + id,
                root,
                start + NanoDuration.ofMillis(children.size() + 1L).getNanos(),
                millis)));
        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(span(OPERATION, root, "", start, rootMillis)));
        byParent.put(root, children);
        return new Trace(id + "0".repeat(31), byParent);
    }

    // One root span running now, lasting the given number of milliseconds. The duration constraint
    // widens with each longer one, which is the change a wind-back takes back off.
    private static Trace trace(final String id, final int durationMillis) {
        final long start = System.currentTimeMillis() * 1_000_000L;
        final Span root = Span.builder()
                .name(OPERATION)
                .spanId("r" + id)
                .parentSpanId("")
                .kind(SpanKind.SPAN_KIND_INTERNAL)
                .startTimeUnixNano(Long.toString(start))
                .endTimeUnixNano(Long.toString(start + NanoDuration.ofMillis(durationMillis).getNanos()))
                .build();
        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(root));
        return new Trace(id + "0".repeat(31), byParent);
    }
}
