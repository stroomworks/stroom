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

import stroom.learningflow.mapping.HeldOut.Division;
import stroom.learningflow.mapping.HeldOut.Outcome;
import stroom.learningflow.mapping.HeldOut.Split;
import stroom.learningflow.scenario.Scenarios;
import stroom.learningflow.transformation.AiXsltAllowList;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the held-out harness offline, with translations written by hand, so that what the live run reports
/// can be trusted.
class TestHeldOut {

    @Test
    void everySplitHoldsBackItsCodeAndLeavesTheRest() {
        final Map<String, List<Integer>> sizes = HeldOut.splits().stream().collect(Collectors.toMap(Split::name,
                split -> {
                    final Division division = HeldOut.divide(split);
                    return List.of(division.visible().records().size(), division.held().size());
                }));

        assertThat(sizes).containsEntry("fixed-width-denied", List.of(20, 10))
                .containsEntry("fixed-width-logoff", List.of(25, 5))
                .containsEntry("csv-multiline-delete", List.of(15, 5))
                .containsEntry("windows-security-4634", List.of(10, 5))
                .containsEntry("records-json-logout", List.of(9, 3))
                .containsEntry("records-json-failure", List.of(10, 2));
    }

    @Test
    void theReferenceStylesheetGetsTheHeldRecordsRightBecauseItWasWrittenKnowingThem() {
        final Division division = HeldOut.divide(split("fixed-width-denied"));
        final String reference = Scenarios.resource("fixed-width.xsl");

        assertThat(division.held()).allSatisfy(held -> assertThat(HeldOut.grade(reference, held))
                .isEqualTo(Outcome.SILENT_RIGHT));
    }

    @Test
    void aMappingLearnedWithoutTheCodeDeclaresItsRecords() {
        final Division division = HeldOut.divide(split("fixed-width-denied"));
        final String stylesheet = compiled(mapping().replace(", \"DENIED\": \"false\"", ""), division);

        assertThat(division.held()).allSatisfy(held -> assertThat(HeldOut.grade(stylesheet, held))
                .isEqualTo(Outcome.DECLARED));
    }

    @Test
    void aTranslationThatGuessesWronglyIsCaught() {
        final Division division = HeldOut.divide(split("fixed-width-logoff"));
        final String stylesheet = compiled(mapping().replace("\"LOGOFF\": \"Logoff\"", "\"LOGOFF\": \"Logon\""),
                division);

        assertThat(division.held()).allSatisfy(held -> assertThat(HeldOut.grade(stylesheet, held))
                .isEqualTo(Outcome.SILENT_WRONG));
    }

    private static String mapping() {
        return ComparisonHarness.resource("/stroom/learningflow/mapping/fixed-width.mapping.json");
    }

    private static String compiled(final String json, final Division division) {
        // Learned from the records the code was held back from, as the live run learns
        final MappingCandidate candidate = MappingCandidate.of(json, ComparisonHarness.TARGET,
                AiXsltAllowList.hardCoded(), division.visible().records(), ComparisonHarness.FACTS.receivedMs());
        assertThat(candidate.problems()).isEmpty();
        return candidate.stylesheet();
    }

    private static Split split(final String name) {
        return HeldOut.splits().stream().filter(split -> split.name().equals(name)).findFirst().orElseThrow();
    }
}
