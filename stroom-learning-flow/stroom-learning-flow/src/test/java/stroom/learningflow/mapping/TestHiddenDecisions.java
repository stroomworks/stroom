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

import stroom.learningflow.transformation.AiXsltAllowList;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestHiddenDecisions {

    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();
    private static final List<String> RECORDS = TestMappingCompiler.RECORDS;
    private static final String SUCCESS = "\"EventDetail/Authenticate/Outcome/Success\": \"$granted\"";

    @Test
    void aMappingThatDecidesThroughATableIsLeftAlone() {
        assertThat(HiddenDecisions.find(TestMappingCompiler.mapping(), PROFILE, RECORDS)).isEmpty();
    }

    @Test
    void eachFormOfADecisionTheSyntaxRulesLetThroughIsFound() {
        for (final String decision : List.of(
                "exists(data[@name='result'][normalize-space(@value) = 'GRANTED'])",
                "compare($result, 'GRANTED') = 0",
                "string-length($result) = 7")) {
            final String json = withSuccess(decision);
            assertThat(json).contains(decision);
            assertThat(MappingExpressions.read(decision, "records:2", MappingExpressions.Use.VALUE,
                    AiXsltAllowList.hardCoded()).problems()).describedAs(decision).isEmpty();

            assertThat(HiddenDecisions.find(TestMappingCompiler.mapping(json), PROFILE, RECORDS)).describedAs(decision)
                    .singleElement().satisfies(problem -> {
                        assertThat(problem.pointer()).isEqualTo("/output/EventDetail~1Authenticate~1Outcome~1Success");
                        assertThat(problem.message()).contains("changes when the field result changes")
                                .contains("through a table");
                    });
        }
    }

    @Test
    void aComparisonWithAValueThatHoldsAStringIsFound() {
        final String json = withSuccess("$result = $yes").replace("\"values\": {",
                "\"values\": {\n    \"yes\": \"'GRANTED'\",");
        assertThat(json).contains("\"yes\": \"'GRANTED'\"");

        assertThat(HiddenDecisions.find(TestMappingCompiler.mapping(json), PROFILE, RECORDS)).hasSize(1);
    }

    @Test
    void aCodeCopiedOrChangedInCaseIsACopyNotADecision() {
        final String json = TestMappingCompiler.FIXED_WIDTH.replace(
                "\"EventDetail/Authenticate/Outcome/Description\": \"$reason\"",
                "\"EventDetail/Authenticate/Outcome/Description\": \"lower-case($result)\"");
        assertThat(json).contains("lower-case($result)");

        assertThat(HiddenDecisions.find(TestMappingCompiler.mapping(json), PROFILE, RECORDS)).isEmpty();
    }

    @Test
    void codesWithSpacesOrDigitsAreTestedToo() {
        for (final String code : List.of("ACCESS GRANTED", "E0")) {
            final List<String> sample = List.of(
                    TestMappingCompiler.fixedWidth("20260921091500", "ALICE", "TSO01", "LOGON", code, "OK"),
                    TestMappingCompiler.fixedWidth("20260921091538", "BOB", "TSO01", "LOGON", code, "OK"),
                    TestMappingCompiler.fixedWidth("20260921091618", "CAROL", "TSO01", "LOGON", "OTHER", "OK"));
            final String json = withSuccess("exists(data[@name='result'][normalize-space(@value) = '" + code
                                            + "'])");

            assertThat(HiddenDecisions.find(TestMappingCompiler.mapping(json), PROFILE, sample)).describedAs(code)
                    .hasSize(1);
        }
    }

    @Test
    void aShortenedCopyOfACodeIsACopyNotADecision() {
        for (final String shortened : List.of("substring($result, 1, 3)", "translate($result, '0123456789', '')")) {
            final String json = TestMappingCompiler.FIXED_WIDTH.replace(
                    "\"EventDetail/Authenticate/Outcome/Description\": \"$reason\"",
                    "\"EventDetail/Authenticate/Outcome/Description\": \"" + shortened + "\"");
            assertThat(json).contains(shortened);

            assertThat(HiddenDecisions.find(TestMappingCompiler.mapping(json), PROFILE, RECORDS)).describedAs(shortened)
                    .isEmpty();
        }
    }

    @Test
    void aDecisionOnARareValueAfterARunOfCommonOnesIsFound() {
        final List<String> sample = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            sample.add(TestMappingCompiler.fixedWidth("20260921091500", "USER" + (i % 3), "TSO01", "LOGON",
                    i < 12 || i % 4 != 0
                            ? "SUCCESS"
                            : "FAILURE", "OK"));
        }
        final String json = withSuccess("string(not(exists(data[@name='result'][normalize-space(@value) = "
                                        + "'FAILURE'])))");

        assertThat(HiddenDecisions.find(TestMappingCompiler.mapping(json), PROFILE, sample)).hasSize(1);
    }

    @Test
    void partOfACodeIsACopyNotADecision() {
        for (final String part : List.of("substring-after($action, 'LOG')", "substring($action, 1, 3)")) {
            final String json = TestMappingCompiler.FIXED_WIDTH.replace(
                    "\"EventDetail/Authenticate/Outcome/Description\": \"$reason\"",
                    "\"EventDetail/Authenticate/Outcome/Description\": \"" + part + "\"");
            assertThat(json).contains(part);

            assertThat(HiddenDecisions.find(TestMappingCompiler.mapping(json), PROFILE, RECORDS)).describedAs(part)
                    .isEmpty();
        }
    }

    @Test
    void theValidatorRefusesIt() {
        final String json = withSuccess("compare($result, 'GRANTED') = 0");

        assertThat(MappingValidator.validate(TestMappingCompiler.mapping(json), PROFILE, AiXsltAllowList.hardCoded(),
                RECORDS)).extracting(MappingProblem::message)
                .anySatisfy(message -> assertThat(message).contains("decides what"));
    }

    /// The fixed-width mapping deciding Success with an expression instead of its table, which is removed.
    private static String withSuccess(final String decision) {
        final String json = TestMappingCompiler.FIXED_WIDTH
                .replace("""
                        ,
                            "granted": {
                              "from": "$result",
                              "rows": { "GRANTED": "true", "DENIED": "false" }
                            }""", "")
                .replace(SUCCESS, "\"EventDetail/Authenticate/Outcome/Success\": \"" + decision + "\"");
        assertThat(json).doesNotContain("$granted");
        return json;
    }
}
