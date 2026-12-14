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

package stroom.pathways.client.view;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A duration written as a number and a unit, and read back again.
 */
class TestDurationText {

    @Test
    void writingThenReadingGivesTheSameNanoseconds() {
        for (final long nanos : new long[]{1, 999, 1_000, 1_500_000_001, 2_000_000_000, 1_000_000_007}) {
            final String unit = DurationText.unitOf(nanos);
            assertThat(DurationText.parse(DurationText.format(nanos, unit), unit))
                    .as("%d ns", nanos)
                    .isEqualTo(nanos);
        }
    }

    @Test
    void theUnitIsTheLargestTheDurationIsAtLeastOneOf() {
        assertThat(DurationText.unitOf(1)).isEqualTo("ns");
        assertThat(DurationText.unitOf(999)).isEqualTo("ns");
        assertThat(DurationText.unitOf(1_000)).isEqualTo("µs");
        assertThat(DurationText.unitOf(999_999)).isEqualTo("µs");
        assertThat(DurationText.unitOf(1_000_000)).isEqualTo("ms");
        assertThat(DurationText.unitOf(999_999_999)).isEqualTo("ms");
        assertThat(DurationText.unitOf(1_000_000_000)).isEqualTo("s");
    }

    @Test
    void trailingZerosAreDroppedAndAWholeNumberHasNoPoint() {
        assertThat(DurationText.format(1_500_000, "ms")).isEqualTo("1.5");
        assertThat(DurationText.format(1_250, "µs")).isEqualTo("1.25");
        assertThat(DurationText.format(1_000_000_007, "s")).isEqualTo("1.000000007");
        assertThat(DurationText.format(2_000_000_000, "s")).isEqualTo("2");
        assertThat(DurationText.format(999, "ns")).isEqualTo("999");
    }

    @Test
    void textThatIsNotANumberOfZeroOrMoreReadsAsNothing() {
        assertThat(DurationText.parse("", "ms")).isNull();
        assertThat(DurationText.parse("   ", "ms")).isNull();
        assertThat(DurationText.parse("abc", "ms")).isNull();
        assertThat(DurationText.parse("-1", "ms")).isNull();
        assertThat(DurationText.parse("NaN", "ms")).isNull();
        assertThat(DurationText.parse("Infinity", "ms")).isNull();
        assertThat(DurationText.parse("-Infinity", "ms")).isNull();
    }

    @Test
    void anUnknownUnitIsReadAsNanoseconds() {
        assertThat(DurationText.parse("5", "min")).isEqualTo(5L);
        assertThat(DurationText.parse(" 1.5 ", "ms")).isEqualTo(1_500_000L);
    }
}
