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
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.svg.shared.SvgImage;
import stroom.util.shared.Expander;
import stroom.util.shared.NullSafe;
import stroom.util.shared.TreeRow;

import java.util.Objects;

/**
 * One line of the changes list: either a trace, one change that trace made, or one change a lock refused
 * it from making.
 *
 * <p>A single trace can teach a model fifty things at once, all stamped with the same time, which buries
 * everything around it. So the list holds a row per trace that opens to show what it changed — and now
 * also what it was stopped from changing.
 *
 * <p>This is a view of the history rather than part of it — {@link PathwayMutation} and
 * {@link PathwayViolation} are shared with the server and say nothing about being drawn.
 */
class MutationRow implements TreeRow {

    enum Kind {
        TRACE,
        MUTATION,
        VIOLATION
    }

    private final Kind kind;
    private final PathwayMutation mutation;
    private final PathwayViolation violation;
    private final String traceId;
    private final String group;
    private final NanoTime time;
    private final long sequence;
    // What marks two rebuilt rows as the same row, within a kind: a mutation by its unique sequence, a
    // violation by its whole self (its sequence is the model version and not unique), a trace by its
    // group.
    private final Object key;
    private final Expander expander;
    // For a trace row, what its group holds, so the row is tinted by it: blue where everything took, red
    // where everything was refused, orange where it was both. Meaningless for the change rows themselves.
    private final boolean traceHasMutations;
    private final boolean traceHasViolations;

    private MutationRow(final Kind kind,
                        final PathwayMutation mutation,
                        final PathwayViolation violation,
                        final String traceId,
                        final String group,
                        final NanoTime time,
                        final long sequence,
                        final Object key,
                        final Expander expander,
                        final boolean traceHasMutations,
                        final boolean traceHasViolations) {
        this.kind = kind;
        this.mutation = mutation;
        this.violation = violation;
        this.traceId = traceId;
        this.group = group;
        this.time = time;
        this.sequence = sequence;
        this.key = key;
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
        return new MutationRow(Kind.TRACE, null, null, traceId, group, time, sequence,
                "T:" + group, new Expander(0, expanded, false), hasMutations, hasViolations);
    }

    static MutationRow change(final PathwayMutation mutation) {
        return new MutationRow(Kind.MUTATION, mutation, null, mutation.getTraceId(), groupOf(mutation),
                mutation.getTime(), mutation.getSequence(), "M:" + mutation.getSequence(),
                new ChangeExpander(1, false, true, iconFor(mutation.getType())), false, false);
    }

    static MutationRow violation(final PathwayViolation violation) {
        return new MutationRow(Kind.VIOLATION, null, violation, violation.getTraceId(),
                groupOf(violation), violation.getTime(), violation.getSequence(), violation,
                new ChangeExpander(1, false, true, SvgImage.DISABLE), false, false);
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

    /**
     * What ties a change to the row it sits under.
     *
     * <p>A trace writes everything it taught the model in one go, so its id names the group. The
     * narrowing has no trace to name, and naming none would put every change it has ever made under
     * one row: opening one run would open them all, and picking one out would pick out the lot. Every
     * change a single run makes to a pathway is stamped with the same instant, so that names it
     * instead.
     */
    static String groupOf(final PathwayMutation mutation) {
        return mutation.getTraceId() != null
                ? mutation.getTraceId()
                : "narrowed:" + NullSafe.get(mutation.getTime(), NanoTime::toEpochNanos);
    }

    // A violation always comes from a trace, so its id always names the group — and that is the same id
    // the trace's mutations group under, so the two sit together.
    static String groupOf(final PathwayViolation violation) {
        return violation.getTraceId() != null
                ? violation.getTraceId()
                : "violation:" + NullSafe.get(violation.getTime(), NanoTime::toEpochNanos);
    }

    /**
     * The change this row shows, or null where the row is a trace or a violation.
     */
    PathwayMutation getMutation() {
        return mutation;
    }

    /**
     * The refused change this row shows, or null where the row is a trace or a mutation.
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

    NanoTime getTime() {
        return time;
    }

    /**
     * The point in the history this row winds the model back to. For a mutation its own place; for a
     * violation the model version it was refused against.
     */
    long getSequence() {
        return sequence;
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
        final MutationRow row = (MutationRow) o;
        return kind == row.kind && Objects.equals(key, row.key);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, key);
    }
}
