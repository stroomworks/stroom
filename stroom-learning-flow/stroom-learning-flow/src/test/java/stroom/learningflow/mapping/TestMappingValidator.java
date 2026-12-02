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

class TestMappingValidator {

    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();
    private static final String FIXED_WIDTH = TestMappingCompiler.FIXED_WIDTH;

    @Test
    void aDecisionInAValueIsRefusedWhereItIsWritten() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace("\"$authAction\"",
                "\"if ($action = 'LOGON') then 'Logon' else 'Logon'\""), List.of());

        assertThat(problems).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/event/EventDetail~1Authenticate~1Action");
            assertThat(problem.message()).contains("Put the decision in a table");
        });
    }

    @Test
    void anUndeclaredNameIsRefusedListingTheOnesThereAre() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace("\"$terminal\"", "\"$host\""),
                List.of());

        assertThat(problems).singleElement().satisfies(problem -> assertThat(problem.message())
                .startsWith("$host is not declared")
                .contains("$terminal"));
    }

    @Test
    void aValueMayUseOnlyTheValuesBeforeIt() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"time\": \"data[@name='time']/@value\"", "\"time\": \"concat($user, '')\""), List.of());

        assertThat(problems).singleElement().satisfies(problem -> assertThat(problem.message())
                .contains("$user is declared after this value"));
    }

    @Test
    void aValueMayNotUseATable() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"reason\": \"normalize-space(data[@name='reason']/@value)\"", "\"reason\": \"$granted\""),
                List.of());

        assertThat(problems).anySatisfy(problem -> assertThat(problem.message())
                .contains("$granted is a table, which a value may not use"));
    }

    @Test
    void aTableNobodyUsesIsRefused() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"EventDetail/Authenticate/Outcome/Success\": \"$granted\"",
                "\"EventDetail/Authenticate/Outcome/Success\": \"'true'\""), List.of());

        assertThat(problems).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/tables/granted");
            assertThat(problem.message()).contains("not used");
        });
    }

    @Test
    void aPathNotInTheSchemaIsRefused() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace("EventSource/Device/HostName",
                "EventSource/Device/Hostname"), List.of());

        assertThat(problems).singleElement().satisfies(problem -> assertThat(problem.message())
                .contains("Device has no \"Hostname\""));
    }

    @Test
    void aRequiredChildLeftOutIsRefusedSayingWhatToAdd() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"EventSource/System/Environment\": \"'Production'\",", ""), List.of());

        assertThat(problems).singleElement().satisfies(problem -> assertThat(problem.message())
                .isEqualTo("EventSource/System must hold Environment. Add a path for "
                           + "EventSource/System/Environment."));
    }

    @Test
    void theEventMustHaveItsOwnRequiredParts() {
        final String noTime = FIXED_WIDTH.replace(
                "\"EventTime/TimeCreated\": \"stroom:format-date($time, 'yyyyMMddHHmmss')\",", "");

        assertThat(validate(noTime, List.of())).singleElement().satisfies(problem -> assertThat(problem.message())
                .startsWith("Event must hold EventTime"));
    }

    @Test
    void anElementMustMakeTheChoiceItsSchemaRequires() {
        final String noDevice = FIXED_WIDTH.replace("\"EventSource/Device/HostName\": \"$terminal\",",
                "\"EventSource/Client/HostName\": \"$terminal\",");

        assertThat(validate(noDevice, List.of())).singleElement().satisfies(problem -> assertThat(problem.message())
                .isEqualTo("EventSource must hold one of Device, Door. Add a path for one of them, e.g. "
                           + "EventSource/Device/..."));
    }

    @Test
    void aTableThatChoosesAnElementTheSchemaDoesNotAllowThereIsRefused() {
        final String mapping = FIXED_WIDTH.replace("\"EventDetail/Authenticate/Action\": \"$authAction\"",
                "\"EventDetail/{$authAction}/Action\": \"'Logon'\"");

        assertThat(validate(mapping, List.of())).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/tables/authAction");
            assertThat(problem.message()).contains("gives \"Logon\", which EventDetail may not hold");
        });
    }

    @Test
    void aValueThatFindsNothingInTheSampleIsRefused() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace("data[@name='terminal']",
                "data[@name='termnial']"), TestMappingCompiler.RECORDS);

        assertThat(problems).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/values/terminal");
            assertThat(problem.message()).contains("finds nothing in any record of the sample");
        });
    }

    @Test
    void aPathInTheEventThatFindsNothingInTheSampleIsRefused() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"EventSource/User/Id\": \"$user\"", "\"EventSource/User/Id\": \"data[@name='usr']/@value\""),
                TestMappingCompiler.RECORDS);

        assertThat(problems).singleElement().satisfies(problem ->
                assertThat(problem.pointer()).isEqualTo("/event/EventSource~1User~1Id"));
    }

    @Test
    void aRecordElementTheSampleDoesNotHaveIsRefused() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace("\"record\": \"record\"",
                "\"record\": \"row\""), TestMappingCompiler.RECORDS);

        assertThat(problems).singleElement().satisfies(problem ->
                assertThat(problem.pointer()).isEqualTo("/record"));
    }

    @Test
    void aFunctionOffTheListIsRefused() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace("stroom:meta('System')",
                "stroom:lookup('SYSTEMS', $terminal)"), List.of());

        assertThat(problems).singleElement().satisfies(problem ->
                assertThat(problem.message()).startsWith("stroom:lookup() may not be used"));
    }

    @Test
    void theSampleIsNotCheckedUntilEverythingElseIsRight() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH
                .replace("data[@name='terminal']", "data[@name='termnial']")
                .replace("\"$terminal\"", "\"$host\""), TestMappingCompiler.RECORDS);

        assertThat(problems).extracting(MappingProblem::message)
                .noneMatch(message -> message.contains("finds nothing"));
    }

    @Test
    void aRecordPatternWithAPredicateOrFunctionIsRefused() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace("\"record\": \"record\"",
                "\"record\": \"record[data[@name='action']/@value = 'LOGON' or system-property('xsl:vendor')]\""),
                List.of());

        assertThat(problems).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/record");
            assertThat(problem.message()).contains("no predicates or functions");
        });
    }

    @Test
    void remainingFieldsNameOneElementOnly() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"EventDetail/Authenticate/Outcome/Description\": \"$reason\"",
                "\"EventDetail/Description\": { \"remaining\": "
                + "\"data[if (@value = 'OK') then true() else false()]\" }"),
                List.of());

        assertThat(problems).anySatisfy(problem -> assertThat(problem.message())
                .contains("one element name, with no predicate or function"));
    }

    @Test
    void anAttributeStepIsAPlainName() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"EventDetail/TypeId\": \"concat($action, '_', $result)\"",
                "\"EventDetail/TypeId\": \"concat($action, '_', $result)\", "
                + "\"EventDetail/Authenticate/@{if ($action = 'LOGON') then 'a' else 'b'}\": \"'1'\""), List.of());

        assertThat(problems).anySatisfy(problem -> assertThat(problem.message())
                .contains("is not an attribute name"));
    }

    @Test
    void theStepsBelowAnElementATableChoosesAreChecked() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"EventDetail/Authenticate/Action\": \"$authAction\"",
                "\"EventDetail/Authenticate/Action\": \"$authAction\", \"EventDetail/{$detail}/Nonsense\": \"'1'\"")
                .replace("\"tables\": {", "\"tables\": { \"detail\": { \"from\": \"$action\", "
                         + "\"rows\": { \"LOGON\": \"Authenticate\" }, \"otherwise\": { \"skip\": \"x\" } },"),
                List.of());

        assertThat(problems).anySatisfy(problem -> assertThat(problem.message())
                .startsWith("Where the table gives EventDetail/Authenticate/Nonsense")
                .contains("Authenticate has no \"Nonsense\""));
    }

    @Test
    void aSampleValueNoRowCoversIsRefused() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"rows\": { \"GRANTED\": \"true\", \"DENIED\": \"false\" }", "\"rows\": { \"GRANTED\": \"true\" }"),
                TestMappingCompiler.RECORDS);

        assertThat(problems).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/tables/granted/rows");
            assertThat(problem.message()).contains("The sample holds \"DENIED\", which no row covers");
        });
    }

    @Test
    void aKindNoRecordOfTheSampleIsOfIsRefused() {
        final String mapping = KINDS.replace("$action = 'LOGOFF'", "$action = 'CHGPASS'");

        assertThat(validate(mapping, TestMappingCompiler.RECORDS)).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/kinds/1/when");
            assertThat(problem.message()).contains("No record of the sample is of this kind");
        });
    }

    @Test
    void eachKindMustHoldWhatItsOwnEventRequires() {
        final String mapping = KINDS.replace("\"EventDetail/Authenticate/Action\": \"'Logoff'\",", "");

        assertThat(validate(mapping, List.of())).singleElement().satisfies(problem -> assertThat(problem.message())
                .startsWith("Kind \"logoff\": EventDetail/Authenticate must hold Action"));
    }

    @Test
    void aMappingWithKindsIsValid() {
        assertThat(validate(KINDS, TestMappingCompiler.RECORDS)).isEmpty();
    }

    /// The fixed-width feed as kinds: a logon and a logoff, each with its own Authenticate.
    private static final String KINDS = """
            {
              "input": "records:2",
              "record": "record",
              "values": {
                "action": "upper-case(normalize-space(data[@name='action']/@value))",
                "user": "normalize-space(data[@name='user']/@value)"
              },
              "event": {
                "EventTime/TimeCreated": "stroom:format-date(data[@name='time']/@value, 'yyyyMMddHHmmss')",
                "EventSource/System/Name": "'Mainframe'",
                "EventSource/System/Environment": "'Test'",
                "EventSource/Generator": "'Sign-on log'",
                "EventSource/Device/Name": "data[@name='terminal']/@value",
                "EventSource/User/Id": "$user",
                "EventDetail/TypeId": "$action"
              },
              "kinds": [
                { "name": "logon", "when": "$action = 'LOGON'",
                  "event": { "EventDetail/Authenticate/Action": "'Logon'",
                             "EventDetail/Authenticate/User/Id": "$user" } },
                { "name": "logoff", "when": "$action = 'LOGOFF'",
                  "event": { "EventDetail/Authenticate/Action": "'Logoff'",
                             "EventDetail/Authenticate/User/Id": "$user" } }
              ],
              "unmatched": { "skip": "an action the sample did not hold" }
            }
            """;

    private static List<MappingProblem> validate(final String json, final List<String> sample) {
        return MappingValidator.validate(TestMappingCompiler.mapping(json), PROFILE, AiXsltAllowList.hardCoded(),
                sample);
    }
}
