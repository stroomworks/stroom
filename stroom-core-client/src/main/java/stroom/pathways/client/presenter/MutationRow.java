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

import stroom.pathways.shared.ChangeRow;
import stroom.pathways.shared.ChangeSet;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.AbstractRange;
import stroom.pathways.shared.pathway.ConstraintValue;
import stroom.pathways.shared.pathway.HistoryRow;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathwayDifference;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.util.shared.Expander;
import stroom.util.shared.NullSafe;
import stroom.util.shared.TreeRow;

import java.util.Objects;

/**
 * One line of the Changes list: either a change set, or one row inside it.
 *
 * <p>A set is the changes one trace or one user action made, or the differences found on one day the
 * change history does not reach. This is a view of a {@link ChangeRow} and says how it is drawn.
 */
class MutationRow implements TreeRow {

    /** A row with no sequence, because nothing can be stepped to for the day it describes. */
    static final long NO_SEQUENCE = -1L;

    private final ChangeSet set;
    private final HistoryRow row;
    private final Expander expander;

    private MutationRow(final ChangeSet set, final HistoryRow row, final Expander expander) {
        this.set = set;
        this.row = row;
        this.expander = expander;
    }

    /**
     * The line for one row of the list.
     *
     * @param open whether the set is open, which only a set's own line shows.
     */
    static MutationRow of(final ChangeRow changeRow, final boolean open) {
        return changeRow.getChange() == null
                ? new MutationRow(changeRow.getSet(), null, new Expander(0, open, false))
                : new MutationRow(changeRow.getSet(), changeRow.getChange(), new Expander(1, false, true));
    }

    /** The set this line is, or sits under. */
    ChangeSet getSet() {
        return set;
    }

    /** What this line shows, or null where the line is the set itself. */
    HistoryRow getRow() {
        return row;
    }

    /** The change this line shows, or null where it shows anything else. */
    PathwayMutation getMutation() {
        return row instanceof final PathwayMutation mutation
                ? mutation
                : null;
    }

    boolean isParent() {
        return row == null;
    }

    String getTraceId() {
        return row == null
                ? set.getTraceId()
                : row.getTraceId();
    }

    /**
     * When Stroom learnt this change, which the list and the plot above it are ordered by. A day
     * stands at the end of the day it names, which is the moment its model was folded at.
     */
    NanoTime getTime() {
        if (set.getKind() == ChangeSet.Kind.DAY) {
            return NanoTime.ofMillis(endOfDay(set.getDay()));
        }
        final PathwayMutation mutation = getMutation();
        return mutation == null
                ? set.getTime()
                : mutation.getTime();
    }

    /** When the work this line came from ran, which can be long before Stroom learnt from it. */
    NanoTime getRanAt() {
        if (row instanceof final PathwayDifference difference) {
            return difference.getRanAt();
        }
        final PathwayMutation mutation = getMutation();
        return mutation == null
                ? set.getTraceTime()
                : mutation.getTraceTime();
    }

    /**
     * The point in the history this line winds the model back to: the set's last change for a set,
     * the change's own number for a change, and none for a day or anything in one.
     */
    long getSequence() {
        final PathwayMutation mutation = getMutation();
        if (mutation != null) {
            return mutation.getSequence();
        }
        return row == null && set.getLastSequence() != null
                ? set.getLastSequence()
                : NO_SEQUENCE;
    }

    // A trace carries one value, so it can only push out one end of a range. Showing the whole range
    // reads as though the end that stayed put had moved as well. Where the constraint held a single
    // value before, that value was itself the end that moved, so it is shown as it stands.
    String valueText(final boolean after) {
        if (row == null) {
            return "";
        }
        final ConstraintValue value = after
                ? row.getNewValue()
                : row.getOldValue();
        // Only a change says which end of a range it moved, so only a change shows that end on its
        // own. A difference is two days compared and says what the whole bound was either side.
        final PathwayMutation mutation = getMutation();
        if (mutation == null) {
            return NullSafe.toString(value);
        }
        return textOfChange(mutation.getType(), mutation.isOptional(), value, after);
    }

    /**
     * How one side of a change made, or tried, is shown. A change to the optional flag holds the same
     * value either side, so the flag before or after is shown beside it.
     *
     * @param type     what the change was.
     * @param optional whether the constraint is optional once the change is made.
     * @param value    the constraint's value on the side shown, or null where it held none.
     * @param after    whether {@code value} is the side after the change rather than before it.
     * @return the text shown for that side.
     */
    static String textOfChange(final MutationType type,
                               final boolean optional,
                               final ConstraintValue value,
                               final boolean after) {
        if (MutationType.CONSTRAINT_OPTIONAL_EDITED.equals(type)) {
            final boolean side = after
                    ? optional
                    : !optional;
            return NullSafe.toString(value) + (side
                    ? ", optional"
                    : ", required");
        }
        if (value instanceof AbstractRange) {
            final AbstractRange<?> range = (AbstractRange<?>) value;
            final Object end;
            if (MutationType.CONSTRAINT_MIN_EXPANDED.equals(type)) {
                end = range.getMin();
            } else if (MutationType.CONSTRAINT_MAX_EXPANDED.equals(type)) {
                end = range.getMax();
            } else {
                end = null;
            }
            if (end != null) {
                return end.toString();
            }
        }
        return value == null
                ? ""
                : value.toString();
    }

    @Override
    public Expander getExpander() {
        return expander;
    }

    private static long endOfDay(final int day) {
        return ((day + 1L) * 86_400_000L) - 1L;
    }

    /** Whether the two lines are, or sit under, the same set. */
    boolean sameSet(final MutationRow other) {
        return set.getKind() == other.set.getKind() && Objects.equals(setKey(), other.setKey());
    }

    private Object setKey() {
        return set.getKind() == ChangeSet.Kind.DAY
                ? set.getDay()
                : set.getFirstSequence();
    }

    private Object rowKey() {
        final PathwayMutation mutation = getMutation();
        return mutation == null
                ? row
                : mutation.getSequence();
    }

    // The selection must survive the rows being fetched again for every page and toggle.
    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MutationRow other = (MutationRow) o;
        return sameSet(other) && Objects.equals(rowKey(), other.rowKey());
    }

    @Override
    public int hashCode() {
        return Objects.hash(set.getKind(), setKey(), rowKey());
    }
}
