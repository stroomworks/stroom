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

class TestUndecidedOutcomes {

    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();
    private static final String FIXED_WIDTH = TestMappingCompiler.FIXED_WIDTH;
    private static final List<String> RECORDS = TestMappingCompiler.RECORDS;
    /// The fixed-width mapping with no decision about the result: no table for it and no Success.
    private static final String NO_SUCCESS = FIXED_WIDTH
            .replace("""
                    ,
                        "granted": {
                          "from": "$result",
                          "rows": { "GRANTED": "true", "DENIED": "false" }
                        }""", "")
            .replace(",\n    \"EventDetail/Authenticate/Outcome/Success\": \"$granted\"", "");

    @Test
    void aMappingThatDecidesTheOutcomeIsLeftAlone() {
        assertThat(UndecidedOutcomes.find(TestMappingCompiler.mapping(), PROFILE, RECORDS)).isEmpty();
    }

    @Test
    void aCodeCopiedAsTextBesideAnEmptySuccessIsReported() {
        final String copied = NO_SUCCESS.replace("\"EventDetail/Authenticate/Outcome/Description\": \"$reason\"",
                "\"EventDetail/Authenticate/Outcome/Description\": \"$result\"");
        assertThat(copied).doesNotContain("$granted").contains("Outcome/Description\": \"$result\"");

        final List<MappingProblem> problems = UndecidedOutcomes.find(TestMappingCompiler.mapping(copied), PROFILE,
                RECORDS);

        assertThat(problems).singleElement().extracting(MappingProblem::message).asString()
                .contains("The field result holds codes")
                .contains("copies it as text into EventDetail/Authenticate/Outcome/Description")
                .contains("leaves EventDetail/Authenticate/Outcome/Success empty")
                .contains("read it through a table");
    }

    @Test
    void theValidatorRefusesIt() {
        final String copied = NO_SUCCESS.replace("\"EventDetail/Authenticate/Outcome/Description\": \"$reason\"",
                "\"EventDetail/Authenticate/Outcome/Description\": \"$result\"");

        assertThat(MappingValidator.validate(TestMappingCompiler.mapping(copied), PROFILE,
                AiXsltAllowList.hardCoded(), RECORDS))
                .extracting(MappingProblem::message)
                .anySatisfy(message -> assertThat(message).contains("The field result holds codes"));
    }

    @Test
    void aFieldNamedForTheOutcomeAndNotWrittenIsReported() {
        final List<String> records = RECORDS.stream().map(record -> record.replace("name=\"result\"",
                "name=\"outcome\"")).toList();
        final String mapping = NO_SUCCESS.replace("\"result\": \"upper-case(normalize-space(data[@name='result']"
                                                  + "/@value))\",", "")
                .replace("\"EventDetail/TypeId\": \"concat($action, '_', $result)\"",
                        "\"EventDetail/TypeId\": \"$action\"");

        final List<MappingProblem> problems = UndecidedOutcomes.find(TestMappingCompiler.mapping(mapping), PROFILE,
                records);

        assertThat(problems).singleElement().extracting(MappingProblem::message).asString()
                .contains("The field outcome holds codes, and the mapping does not write it");
    }

    @Test
    void aCodeLeftUnwrittenUnderAnotherNameIsNotReported() {
        // Narrow on purpose: a field not named for the element, and not put beside it, may be anything
        final String mapping = NO_SUCCESS.replace("\"result\": \"upper-case(normalize-space(data[@name='result']"
                                                  + "/@value))\",", "")
                .replace("\"EventDetail/TypeId\": \"concat($action, '_', $result)\"",
                        "\"EventDetail/TypeId\": \"$action\"");

        assertThat(UndecidedOutcomes.find(TestMappingCompiler.mapping(mapping), PROFILE, RECORDS)).isEmpty();
    }

    @Test
    void aCodeCopiedIntoAnElementOfItsOwnElsewhereIsNotReported() {
        // The terminal is copied into the device's host name: a name, not a decision about the outcome
        final List<String> records = RECORDS.stream()
                .map(record -> record.replaceAll("value=\"(TSO|CICS)\\d+\"", "value=\"$1\""))
                .toList();

        assertThat(NO_SUCCESS).contains("\"EventSource/Device/HostName\": \"$terminal\"");

        assertThat(UndecidedOutcomes.find(TestMappingCompiler.mapping(NO_SUCCESS), PROFILE, records)).isEmpty();
    }

    @Test
    void aCodeTheEventDecidesThroughAKindIsNotReported() {
        final String kinds = NO_SUCCESS.replace("\"output\": {", """
                "kinds": [
                    { "name": "granted", "when": "$result = 'GRANTED'",
                      "output": { "EventDetail/Authenticate/Outcome/Success": "'true'" } },
                    { "name": "denied", "when": "$result = 'DENIED'",
                      "output": { "EventDetail/Authenticate/Outcome/Success": "'false'" } }
                  ],
                  "output": {""");

        assertThat(UndecidedOutcomes.find(TestMappingCompiler.mapping(kinds), PROFILE, RECORDS)).isEmpty();
    }
}
