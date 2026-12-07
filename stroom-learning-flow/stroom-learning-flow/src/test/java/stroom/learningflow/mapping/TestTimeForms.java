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

package stroom.learningflow.mapping;

import stroom.learningflow.mapping.TimeForms.Resolution;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestTimeForms {

    private static final String T_OFFSET = "yyyy-MM-dd'T'HH:mm:ss[.SSS]XX";
    private static final String SPACE_OFFSET = "yyyy-MM-dd HH:mm:ss[.SSS][ ]XX";

    private static final Instant RECEIVED = Instant.parse("2026-09-21T12:00:00Z");
    private static final Long RECEIVED_MS = RECEIVED.toEpochMilli();

    /// The cases Stroom's own `TestFormatDate` gives for a two-digit year, which `format-date` reads as
    /// 2000–2099 itself; a four-digit year under the same form is still read as written.
    @Test
    void aTwoDigitYearIsReadAsFormatDateReadsIt() {
        assertThat(read("d/M/yy H:mm:ss", "29/08/24 00:00:00")).isEqualTo("2024-08-29T00:00:00Z");
        assertThat(read("M/d/yy H:mm:ss", "08/29/24 00:00:00")).isEqualTo("2024-08-29T00:00:00Z");
        assertThat(read("d/M/yy H:mm:ss", "01/01/99 00:00:00")).isEqualTo("2099-01-01T00:00:00Z");
        assertThat(read("d-MMM-yy H:mm:ss", "18-APR-18 01:01:01")).isEqualTo("2018-04-18T01:01:01Z");
    }

    @Test
    void anOffsetTheTimeCarriesIsUsed() {
        assertThat(read("yyyy-MM-dd'T'HH:mm:ss[.SSS]XXX", "2026-03-01T08:00:01.5+01:00"))
                .isEqualTo("2026-03-01T07:00:01.500Z");
        assertThat(read("dd/MMM/yyyy:HH:mm:ss Z", "10/Oct/2026:13:55:36 -0700")).isEqualTo("2026-10-10T20:55:36Z");
    }

    @Test
    void aTimeWithNoYearTakesItFromWhenTheStreamWasReceived() {
        assertThat(read("MMM d HH:mm:ss", "Sep 20 10:00:00")).isEqualTo("2026-09-20T10:00:00Z");
        // A time later in the year than the stream was received is from the year before
        assertThat(read("MMM d HH:mm:ss", "Dec 31 23:00:00")).isEqualTo("2025-12-31T23:00:00Z");
    }

    @Test
    void anOffsetWithoutAColonOrAfterASpaceIsReadAndKept() {
        // Each is read by a form whose guard matches what its pattern reads, so none is refused and none can
        // be served to format-date as text its pattern cannot read
        assertThat(resolve("2024-03-04T10:00:00+0500").form().name()).isEqualTo(T_OFFSET);
        assertThat(resolve("2024-03-04 10:00:00+0500").form().name()).isEqualTo(SPACE_OFFSET);
        assertThat(resolve("2024-03-04 10:00:00 +05:00").form().name()).isEqualTo(SPACE_OFFSET);
        assertThat(resolve("2024-03-04 10:00:00 Z").form().name()).isEqualTo(SPACE_OFFSET);
        assertThat(read(T_OFFSET, "2024-03-04T10:00:00+0500")).isEqualTo("2024-03-04T05:00:00Z");
        assertThat(read(T_OFFSET, "2024-03-04T10:00:00.250+05:00")).isEqualTo("2024-03-04T05:00:00.250Z");
        assertThat(read(SPACE_OFFSET, "2024-03-04 10:00:00 -0130")).isEqualTo("2024-03-04T11:30:00Z");
        assertThat(read(SPACE_OFFSET, "2024-03-04 10:00:00-01:30")).isEqualTo("2024-03-04T11:30:00Z");
    }

    @Test
    void aZoneNameThatMeansOneOffsetIsReadAsThatOffsetAllYear() {
        final String zoned = "yyyy-MM-dd HH:mm:ss[.SSS] XX";
        assertThat(resolve("2024-03-04 10:00:00 EST").form().name()).isEqualTo(zoned);
        assertThat(read(zoned, "2024-03-04 10:00:00 EST")).isEqualTo("2024-03-04T15:00:00Z");
        assertThat(read(zoned, "2024-07-04 10:00:00 EST")).describedAs("EST is UTC-5 in summer too")
                .isEqualTo("2024-07-04T15:00:00Z");
        assertThat(read(zoned, "2024-07-04 10:00:00 MST")).isEqualTo("2024-07-04T17:00:00Z");
        assertThat(read(zoned, "2024-03-04 10:00:00 utc")).isEqualTo("2024-03-04T10:00:00Z");
        assertThat(read("yyyy-MM-dd'T'HH:mm:ss[.SSS] XX", "2024-03-04T10:00:00 PDT")).isEqualTo("2024-03-04T17:00:00Z");
        assertThat(resolve("2024-07-04 10:00:00 BST").form()).describedAs("BST names more than one zone").isNull();
        assertThat(resolve("2024-07-04 10:00:00 CST").form()).describedAs("so does CST").isNull();
    }

    @Test
    void timesWrittenInTwoWaysNoFormReadsTogetherAreNamedBoth() {
        final Resolution resolution = resolve("2024-03-04T10:00:00Z", "04/03/2024 10:00:00");

        assertThat(resolution.form()).isNull();
        assertThat(resolution.problem()).startsWith("The sample's times are written in more than one way, such as "
                + "\"2024-03-04T10:00:00Z\" and \"04/03/2024 10:00:00\"");
    }

    @Test
    void aStreamMixingTheWaysOfWritingAnOffsetHasOneFormThatReadsThemAll() {
        assertThat(resolve("2024-03-04T10:00:00Z", "2024-03-04T10:00:00+0500", "2024-03-04T10:00:00+05:00",
                "2024-03-04T10:00:00+05").form().name()).isEqualTo(T_OFFSET);
        assertThat(read(T_OFFSET, "2024-03-04T10:00:00+05")).isEqualTo("2024-03-04T05:00:00Z");
    }

    @Test
    void aFormsGuardMatchesOnlyWhatItsPatternReads() {
        final TimeForms.Form colon = TimeForms.named("yyyy-MM-dd'T'HH:mm:ss[.SSS]XXX").orElseThrow();
        assertThat(colon.guard().matcher("2024-03-04T10:00:00+05:00").matches()).isTrue();
        assertThat(colon.guard().matcher("2024-03-04T10:00:00+0500").matches()).isFalse();
    }

    @Test
    void theOneFormThatReadsEveryTimeIsChosen() {
        assertThat(resolve("20260921091500", "20260921091618").form().name()).isEqualTo("yyyyMMddHHmmss");
        assertThat(resolve("2026-09-21T09:16:37.000Z").form().name())
                .isEqualTo(T_OFFSET);
        assertThat(resolve("2026-09-21T09:16:37.1234567Z").form().name())
                .isEqualTo(T_OFFSET);
        assertThat(resolve("Sep  20 10:00:00").form().name()).describedAs("spaces are normalised")
                .isEqualTo("MMM d HH:mm:ss");
    }

    @Test
    void aSampleWhoseEveryDayIsItsMonthTakesTheModelsChoiceWhereItGaveOne() {
        assertThat(TimeForms.resolve(List.of("03/03/2026 10:00:00"), RECEIVED_MS, "M/d/yyyy H:mm:ss").form()
                .name()).isEqualTo("M/d/yyyy H:mm:ss");
    }

    @Test
    void aDayOverTwelveSettlesTheOrderOfDayAndMonth() {
        assertThat(resolve("01/09/2026 10:00:00", "21/09/2026 10:00:00").form().name())
                .isEqualTo("d/M/yyyy H:mm:ss");
    }

    @Test
    void whereNoDayIsAbove12TheReadingNearerToWhenTheStreamWasReceivedWins() {
        // Received 21 September 2026: 01/09 and 02/09 are early September day-first, January and February
        // month-first; 09/01 and 09/02 are the other way round
        assertThat(resolve("01/09/2026 10:00:00", "02/09/2026 10:00:00").form().name())
                .isEqualTo("d/M/yyyy H:mm:ss");
        assertThat(resolve("09/01/2026 10:00:00", "09/02/2026 10:00:00").form().name())
                .isEqualTo("M/d/yyyy H:mm:ss");
    }

    @Test
    void withNoOtherEvidenceDayFirstIsAssumed() {
        // Day and month alike, or nothing to say when the stream was received
        assertThat(resolve("03/03/2026 10:00:00", "03/03/2026 11:00:00").form().name())
                .isEqualTo("d/M/yyyy H:mm:ss");
        assertThat(TimeForms.resolve(List.of("09/01/2026 10:00:00"), null, null).form().name())
                .isEqualTo("d/M/yyyy H:mm:ss");
    }

    @Test
    void aSlashedTimeWithAFractionOfASecondIsRead() {
        // As ausearch -i writes it; 21 is a day, so month-first
        assertThat(resolve("09/21/2025 23:58:02.114", "09/21/2025 23:58:02.118").form().name())
                .isEqualTo("M/d/yyyy H:mm:ss[.SSS]");
        assertThat(read("M/d/yyyy H:mm:ss[.SSS]", "09/21/2025 23:58:02.114"))
                .isEqualTo("2025-09-21T23:58:02.114Z");
        assertThat(resolve("21/09/2025 23:58:02.114").form().name())
                .isEqualTo("d/M/yyyy H:mm:ss[.SSS]");
    }

    @Test
    void aSlashedTimeWithAFractionOfASecondFollowsTheSameDayAndMonthRules() {
        // No day above 12: the reading nearer to when the stream was received wins, as without a fraction
        assertThat(resolve("09/01/2026 10:00:00.5", "09/02/2026 10:00:00.25").form().name())
                .isEqualTo("M/d/yyyy H:mm:ss[.SSS]");
        assertThat(resolve("03/03/2026 10:00:00.100").form().name())
                .isEqualTo("d/M/yyyy H:mm:ss[.SSS]");
    }

    @Test
    void aSlashedTimeWithoutAFractionKeepsTheFormItWasReadWithBefore() {
        assertThat(resolve("01/09/2026 10:00:00", "21/09/2026 10:00:00").form().name())
                .isEqualTo("d/M/yyyy H:mm:ss");
        // Some times with a fraction and some without are read only by the form that allows both
        assertThat(resolve("21/09/2026 10:00:00", "21/09/2026 10:00:01.5").form().name())
                .isEqualTo("d/M/yyyy H:mm:ss[.SSS]");
    }

    @Test
    void theModelsChoiceIsTakenOnlyFromTheFormsThatReadEveryTime() {
        assertThat(TimeForms.resolve(List.of("01/09/2026 10:00:00"), RECEIVED_MS, "M/d/yyyy H:mm:ss").form()
                .name()).isEqualTo("M/d/yyyy H:mm:ss");
        assertThat(TimeForms.resolve(List.of("01/09/2026 10:00:00"), RECEIVED_MS, "yyyyMMddHHmmss").problem())
                .startsWith("\"yyyyMMddHHmmss\" is not one of the forms");
    }

    @Test
    void readingsFarFromWhenTheStreamWasReceivedAreDropped() {
        // A two-digit year is only ever read by a two-digit form, since a form's guard says how many
        // digits its year has
        assertThat(resolve("29/08/26 10:00:00").form().name()).isEqualTo("d/M/yy H:mm:ss");
        // Seconds and milliseconds are told apart by size, and checked against the stream
        assertThat(resolve("1789000000").form().name()).isEqualTo(TimeForms.EPOCH_SECONDS);
        assertThat(resolve("1789000000123").form().name()).isEqualTo(TimeForms.EPOCH_MILLIS);
    }

    @Test
    void aBacklogYearsOlderThanTheStreamIsStillReadByTheOneFormThatReadsIt() {
        // Narrowing only breaks ties: data from 2010 sent in 2026 is not refused
        assertThat(resolve("1000000000").form().name()).isEqualTo(TimeForms.EPOCH_SECONDS);
        assertThat(resolve("2010-01-01 00:00:00", "2010-01-01 00:01:00").form().name())
                .isEqualTo("yyyy-MM-dd HH:mm:ss[.SSS]");
        // Where day-first and month-first both read it, and neither is near when the stream was received,
        // day-first is assumed
        assertThat(resolve("01/02/2010 00:00:00").form().name()).isEqualTo("d/M/yyyy H:mm:ss");
    }

    @Test
    void aTimeNoFormReadsIsReportedWithAnExample() {
        assertThat(resolve("20260921091500", "yesterday").problem())
                .startsWith("None of the time forms Stroom knows reads every time in the sample, such as "
                            + "\"yesterday\"");
    }

    @Test
    void noTimesAtAllIsReported() {
        assertThat(TimeForms.resolve(List.of(), RECEIVED_MS, null).problem()).startsWith("No record of the sample");
    }

    @Test
    void withoutAReceivedTimeNothingIsNarrowed() {
        assertThat(TimeForms.resolve(List.of("1000000000"), null, null).form().name())
                .describedAs("2001, which a received time in 2026 would rule out")
                .isEqualTo(TimeForms.EPOCH_SECONDS);
    }

    private static String read(final String form, final String time) {
        return TimeForms.read(TimeForms.named(form).orElseThrow(), time, RECEIVED).orElseThrow().toString();
    }

    private static Resolution resolve(final String... times) {
        return TimeForms.resolve(List.of(times), RECEIVED_MS, null);
    }
}
