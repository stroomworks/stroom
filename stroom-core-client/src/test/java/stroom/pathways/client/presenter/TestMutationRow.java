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
import stroom.pathways.shared.pathway.ConstraintValue;
import stroom.pathways.shared.pathway.DifferenceType;
import stroom.pathways.shared.pathway.HistoryRow;
import stroom.pathways.shared.pathway.LongRange;
import stroom.pathways.shared.pathway.LongValue;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathwayDifference;
import stroom.pathways.shared.pathway.PathwayMutation;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the Was and Now columns of the Changes list say for one row.
 */
class TestMutationRow {

    private static final ChangeSet SET = new ChangeSet(ChangeSet.Kind.CHANGES,
            1L, 1L, null, null, null, "trace", 0, 1, 0L, false);

    @Test
    void anOptionalFlagChangeShowsTheFlagEitherSide() {
        final MutationRow row = change(MutationType.CONSTRAINT_OPTIONAL_EDITED, true,
                new LongValue(5L), new LongValue(5L));

        assertThat(row.valueText(false)).isEqualTo("5, required");
        assertThat(row.valueText(true)).isEqualTo("5, optional");
    }

    @Test
    void anExpandedRangeShowsOnlyTheEndThatMoved() {
        final MutationRow min = change(MutationType.CONSTRAINT_MIN_EXPANDED, false,
                new LongRange(10L, 20L), new LongRange(5L, 20L));
        final MutationRow max = change(MutationType.CONSTRAINT_MAX_EXPANDED, false,
                new LongRange(10L, 20L), new LongRange(10L, 30L));

        assertThat(min.valueText(false)).isEqualTo("10");
        assertThat(min.valueText(true)).isEqualTo("5");
        assertThat(max.valueText(false)).isEqualTo("20");
        assertThat(max.valueText(true)).isEqualTo("30");
    }

    @Test
    void aSingleValueOrARangeWithNoEndIsShownWhole() {
        final MutationRow single = change(MutationType.CONSTRAINT_MIN_EXPANDED, false,
                new LongValue(10L), new LongRange(5L, 10L));
        final MutationRow open = change(MutationType.CONSTRAINT_MAX_EXPANDED, false,
                new LongRange(10L, null), new LongRange(10L, 30L));

        assertThat(single.valueText(false)).isEqualTo("10");
        assertThat(open.valueText(false)).isEqualTo("10 -> null");
        assertThat(open.valueText(true)).isEqualTo("30");
    }

    @Test
    void noValueIsShownAsNothing() {
        final MutationRow row = change(MutationType.CONSTRAINT_ADDED, false, null, new LongValue(3L));

        assertThat(row.valueText(false)).isEmpty();
        assertThat(row.valueText(true)).isEqualTo("3");
    }

    @Test
    void aSetLineShowsNothing() {
        final MutationRow row = MutationRow.of(new ChangeRow(SET, null), false);

        assertThat(row.valueText(false)).isEmpty();
        assertThat(row.valueText(true)).isEmpty();
    }

    @Test
    void aDifferenceShowsTheWholeValue() {
        final MutationRow row = row(new PathwayDifference(1, null, "n", "duration", DifferenceType.WIDENED,
                new LongRange(10L, 20L), new LongRange(5L, 20L), null, null, null));

        assertThat(row.valueText(false)).isEqualTo("10 -> 20");
        assertThat(row.valueText(true)).isEqualTo("5 -> 20");
    }

    @Test
    void aRefusedChangeShowsItsValuesTheSameWay() {
        assertThat(MutationRow.textOfChange(MutationType.CONSTRAINT_MIN_EXPANDED, false,
                new LongRange(10L, 20L), false)).isEqualTo("10");
        assertThat(MutationRow.textOfChange(MutationType.CONSTRAINT_MIN_EXPANDED, false,
                new LongRange(5L, 20L), true)).isEqualTo("5");
        assertThat(MutationRow.textOfChange(MutationType.CONSTRAINT_OPTIONAL_EDITED, true,
                new LongValue(5L), false)).isEqualTo("5, required");
        assertThat(MutationRow.textOfChange(MutationType.CONSTRAINT_OPTIONAL_EDITED, true,
                new LongValue(5L), true)).isEqualTo("5, optional");
    }

    private static MutationRow change(final MutationType type,
                                      final boolean optional,
                                      final ConstraintValue oldValue,
                                      final ConstraintValue newValue) {
        return row(new PathwayMutation(1L, null, null, 0, "trace", "span", null, "n", "duration",
                type, optional, oldValue, newValue));
    }

    private static MutationRow row(final HistoryRow change) {
        return MutationRow.of(new ChangeRow(SET, change), false);
    }
}
