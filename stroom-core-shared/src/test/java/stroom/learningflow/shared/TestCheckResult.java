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

package stroom.learningflow.shared;

import stroom.util.json.JsonUtil;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests `CheckResult`, the evidence kept with a session about how its candidate did on one check, and in
/// particular that the positions of the events that fell short are kept without changing how a result with
/// none is stored.
class TestCheckResult {

    @Test
    void aResultStoredBeforeFailingEventsWereKeptReadsAsHavingNone() {
        final CheckResult read = JsonUtil.readValue(
                "{\"check\":\"CONFORMANCE\",\"state\":\"GATE\",\"score\":0.65,\"threshold\":1.0}",
                CheckResult.class);

        assertThat(read).isEqualTo(new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.65, 1.0));
        assertThat(read.getFailingRecords()).isEmpty();
        assertThat(read.getFailing()).isZero();
    }

    @Test
    void aResultWithNoFailingEventsIsWrittenAsItWasBefore() {
        final String json = JsonUtil.writeValueAsString(
                new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0, List.of(), 0), false);

        assertThat(json).doesNotContain("failing");
    }

    @Test
    void theFailingEventsAndTheirCountSurviveBeingStored() {
        final CheckResult result = new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.65, 1.0,
                List.of(2, 4, 5), 26);

        final CheckResult read = JsonUtil.readValue(JsonUtil.writeValueAsString(result, false), CheckResult.class);

        assertThat(read).isEqualTo(result);
        assertThat(read.getFailingRecords()).containsExactly(2, 4, 5);
        assertThat(read.getFailing()).isEqualTo(26);
    }

    @Test
    void aCountBelowTheEventsListedIsTakenAsTheNumberListed() {
        assertThat(new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.5, 1.0, List.of(1, 3), null)
                .getFailing()).isEqualTo(2);
        assertThat(new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.5, 1.0, List.of(1, 3), 1)
                .getFailing()).isEqualTo(2);
        assertThat(new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.5, 1.0, null, 7)
                .getFailing()).describedAs("nothing listed means none fell short").isZero();
    }
}
