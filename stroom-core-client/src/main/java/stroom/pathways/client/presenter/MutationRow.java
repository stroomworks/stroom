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

package stroom.pathways.client.presenter;

import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.HistoryRow;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathwayDifference;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.svg.shared.SvgImage;
import stroom.util.shared.Expander;
import stroom.util.shared.NullSafe;
import stroom.util.shared.TreeRow;

import java.util.Objects;

/**
 * One line of the changes list: a trace, one change that trace made, one change a lock refused it from
 * making, a day the change history does not reach, or one difference found on such a day.
 *
 * <p>A single trace can teach a model fifty things at once, all stamped with the same time, which buries
 * everything around it. So the list holds a row per trace that opens to show what it changed — and what
 * it was stopped from changing. Days the history does not reach are folded the same way: a day row that
 * opens to show what moved between it and the day before.
 *
 * <p>This is a view of the history rather than part of it — {@link PathwayMutation},
 * {@link PathwayDifference} and {@link PathwayViolation} are shared with the server and say nothing
 * about being drawn.
 */
class MutationRow implements TreeRow {

    enum Kind {
        TRACE,
        MUTATION,
        VIOLATION
    }

    // The kind of change row this is, or null where the row is a day or a day's difference - neither of
    // which is a trace, a mutation or a violation.
    private final Kind kind;
    // What this row shows for the two history kinds: a mutation for a change, a difference for a day's
    // difference, null for a trace, a violation or a day.
    private final HistoryRow row;
    // The refused change this row shows, or null for everything else. Held apart from row because a
    // violation is not a HistoryRow.
    private final PathwayViolation violation;
    private final String traceId;
    private final String group;
    private final NanoTime time;
    private final NanoTime ranAt;
    private final long sequence;
    private final long position;
    // Whether this is a header the rows beneath it sit under - a trace or a day - rather than one of
    // those rows.
    private final boolean parent;
    private final Expander expander;
    // For a trace row, what its group holds, so the row is tinted by it: blue where everything took, red
    // where everything was refused, orange where it was both. Meaningless for the other rows.
    private final boolean traceHasMutations;
    private final boolean traceHasViolations;

    private MutationRow(final Kind kind,
                        final HistoryRow row,
                        final PathwayViolation violation,
                        final String traceId,
                        final String group,
                        final NanoTime time,
                        final NanoTime ranAt,
                        final long sequence,
                        final long position,
                        final boolean parent,
                        final Expander expander,
                        final boolean traceHasMutations,
                        final boolean traceHasViolations) {
        this.kind = kind;
        this.row = row;
        this.violation = violation;
        this.traceId = traceId;
        this.group = group;
        this.time = time;
        this.ranAt = ranAt;
        this.sequence = sequence;
        this.position = position;
        this.parent = parent;
        this.expander = expander;
        this.traceHasMutations = traceHasMutations;
        this.traceHasViolations = traceHasViolations;
    }

    /**
     * @param sequence       the last change the trace made, so selecting the trace shows the model as the
     *                       trace left it rather than as it stood partway through. For a trace that only
     *                       had changes refused, the model it was refused against.
     * @param hasMutations   whether the group holds any changes that took.
     * @param hasViolations  whether the group holds any refused changes. Both tint the row.
     */
    static MutationRow trace(final String traceId,
                             final String group,
                             final NanoTime time,
                             final long sequence,
                             final boolean expanded,
                             final boolean hasMutations,
                             final boolean hasViolations) {
        return new MutationRow(Kind.TRACE, null, null, traceId, group, time, null, sequence,
                sequence, true, new Expander(0, expanded, false), hasMutations, hasViolations);
    }

    static MutationRow change(final PathwayMutation mutation) {
        return new MutationRow(Kind.MUTATION, mutation, null, mutation.getTraceId(),
                PathwayMutation.groupOf(mutation), mutation.getTime(), mutation.getTraceTime(),
                mutation.getSequence(), mutation.getSequence(), false,
                new ChangeExpander(1, false, true, iconFor(mutation.getType())), false, false);
    }

    static MutationRow violation(final PathwayViolation violation) {
        return new MutationRow(Kind.VIOLATION, null, violation, violation.getTraceId(),
                groupOf(violation), violation.getTime(), violation.getTraceTime(),
                violation.getSequence(), violation.getSequence(), false,
                new ChangeExpander(1, false, true, SvgImage.DISABLE), false, false);
    }

    /**
     * The row a day's differences sit under.
     *
     * <p>A day rather than a trace, because no trace made these: they are two days compared, and the
     * day is the whole of where they sit in time. No sequence either - picking this shows the model
     * as that day ended, which is what picking the date does, rather than a place in a history that
     * has none for these days.
     */
    static MutationRow day(final int day, final boolean expanded) {
        return new MutationRow(null, null, null, null, groupOfDay(day),
                NanoTime.ofMillis(endOfDay(day)), null, NO_SEQUENCE, positionOfDay(day), true,
                new Expander(0, expanded, false), false, false);
    }

    static MutationRow difference(final PathwayDifference difference) {
        return new MutationRow(null, difference, null, difference.getTraceId(),
                groupOfDay(difference.getDay()), NanoTime.ofMillis(endOfDay(difference.getDay())),
                difference.getRanAt(), NO_SEQUENCE, positionOfDay(difference.getDay()), false,
                new Expander(1, false, true), false, false);
    }

    // The symbol a mutation shows, by what kind of change it was: a node appearing or going, a constraint
    // appearing, or an existing constraint moving. The three answer to the three locks, so a reader sees
    // at a glance which kind of change each row is — the same three kinds a violation is refused on.
    private static SvgImage iconFor(final MutationType type) {
        if (type == null) {
            return SvgImage.EDIT;
        }
        return switch (type) {
            // Node discovery: a node or pathway root appearing, or a node leaving and coming back.
            case PATHWAY_ADDED, NODE_ADDED, NODE_RETIRED, NODE_REVIVED, PATH_DROPPED -> SvgImage.NODES;
            // Constraint discovery: a constraint the node had not held before.
            case CONSTRAINT_ADDED -> SvgImage.LINK;
            // Constraint mutation: an existing constraint moving, loosening or giving up — everything else.
            default -> SvgImage.EDIT;
        };
    }

    // A violation always comes from a trace, so its id always names the group — and that is the same id
    // the trace's mutations group under, so the two sit together.
    static String groupOf(final PathwayViolation violation) {
        return violation.getTraceId() != null
                ? violation.getTraceId()
                : "violation:" + NullSafe.get(violation.getTime(), NanoTime::toEpochNanos);
    }

    static String groupOfDay(final int day) {
        return "day:" + day;
    }

    // Days stand before every change, because a model comes into being with its first change and
    // these are the days before that. Far enough before that no sequence can reach them, which is
    // the same offset the reader orders the two kinds by.
    private static long positionOfDay(final int day) {
        return Long.MIN_VALUE + day;
    }

    // A date means the end of the day it names, which is the moment the model it stands for was
    // folded at.
    private static long endOfDay(final int day) {
        return ((day + 1L) * 86_400_000L) - 1L;
    }

    /** A row with no sequence, because nothing can be stepped to for the day it describes. */
    static final long NO_SEQUENCE = -1L;

    /**
     * What this row shows, or null where the row is the thing the rows beneath it sit under - the
     * trace that made them, or the day they were found on - or a refused change, which is not a
     * {@link HistoryRow}.
     */
    HistoryRow getRow() {
        return row;
    }

    /** The change this row shows, or null where it shows anything else. */
    PathwayMutation getMutation() {
        return row instanceof final PathwayMutation mutation
                ? mutation
                : null;
    }

    /**
     * The refused change this row shows, or null where the row is anything else.
     */
    PathwayViolation getViolation() {
        return violation;
    }

    boolean isTrace() {
        return kind == Kind.TRACE;
    }

    boolean isViolation() {
        return kind == Kind.VIOLATION;
    }

    boolean isParent() {
        return parent;
    }

    // What this trace row's group holds. Only a trace row answers meaningfully.
    boolean traceHasMutations() {
        return traceHasMutations;
    }

    boolean traceHasViolations() {
        return traceHasViolations;
    }

    String getTraceId() {
        return traceId;
    }

    String getGroup() {
        return group;
    }

    /**
     * When Stroom learnt this change. What the row is placed by, because the plot above the list runs
     * on that clock and so does the order the list is in.
     */
    NanoTime getTime() {
        return time;
    }

    /**
     * When the work this change came from ran, which is what the list shows. A trace can be loaded
     * long after it ran, so the two differ, and it is the first a reader is asking about.
     */
    NanoTime getRanAt() {
        return ranAt;
    }

    /**
     * The point in the history this row winds the model back to. For a mutation its own place; for a
     * violation the model version it was refused against.
     */
    long getSequence() {
        return sequence;
    }

    /**
     * Where this row stands when the model's whole life is walked from its beginning.
     *
     * <p>Not the sequence. A day has none, and every day described this way came before the first
     * change, so stepping has to put them first and then walk the changes. Within the days the day
     * itself is the order, within the changes it is the sequence.
     */
    long getPosition() {
        return position;
    }

    @Override
    public Expander getExpander() {
        return expander;
    }

    // Rows are rebuilt every time the list is drawn, so what marks two of them as the same row is what
    // they stand for, not the object. Without this a trace would close again as soon as it was opened.
    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MutationRow other = (MutationRow) o;
        // The group and the row itself as well as the sequence: a difference has no sequence, so every
        // difference row would otherwise be the same row as every other; a violation is no HistoryRow,
        // so it is carried apart and told apart by its own value.
        return sequence == other.sequence
               && Objects.equals(group, other.group)
               && Objects.equals(row, other.row)
               && Objects.equals(violation, other.violation);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sequence, group, row, violation);
    }
}
