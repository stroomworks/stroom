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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingValidator {

    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();
    private static final String FIXED_WIDTH = TestMappingCompiler.FIXED_WIDTH;

    @Test
    void aDecisionInAValueIsRefusedWhereItIsWritten() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace("\"$authAction\"",
                "\"if ($action = 'LOGON') then 'Logon' else 'Logon'\""), List.of());

        assertThat(problems).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/output/EventDetail~1Authenticate~1Action");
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
        final String noTime = FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" },", "");

        assertThat(validate(noTime, List.of())).singleElement().satisfies(problem -> assertThat(problem.message())
                .startsWith("Event must hold EventTime"));
    }

    @Test
    void theTimeIsNotWrittenAsAPathButNamedWithTime() {
        final String asPath = FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" },", "")
                .replace("\"EventSource/User/Id\": \"$user\",",
                        "\"EventSource/User/Id\": \"$user\", \"EventTime/TimeCreated\": \"$time\",");

        assertThat(validate(asPath, List.of())).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/output/EventTime~1TimeCreated");
            assertThat(problem.message()).startsWith("Do not write the time here").contains("\"time\"");
        });
    }

    @Test
    void theTimeAndAPathForItAreNotBothWritten() {
        final String both = FIXED_WIDTH.replace("\"EventSource/User/Id\": \"$user\",",
                "\"EventSource/User/Id\": \"$user\", \"EventTime/TimeCreated\": \"$time\",");

        assertThat(validate(both, List.of())).singleElement().satisfies(problem -> assertThat(problem.message())
                .isEqualTo("\"time\" fills EventTime/TimeCreated. Leave this path out."));
    }

    @Test
    void aTimeThatIsChangedIsRefused() {
        assertThat(validate(FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" }",
                "\"time\": { \"from\": \"concat('20', $time)\" }"), List.of()))
                .singleElement().satisfies(problem -> assertThat(problem.pointer()).isEqualTo("/time/from"));
    }

    @Test
    void aTimedMappingUnderWhichNoSampleRecordBecomesAnEventIsRefusedRatherThanThrowing() {
        final String json = FIXED_WIDTH.replace("\"record\": \"record\",",
                "\"record\": \"record\",\n  \"kinds\": [{\"name\": \"all\", \"when\": \"true()\", "
                + "\"skip\": \"heartbeats\"}],");
        assertThat(json).contains("heartbeats");

        assertThat(validate(json, TestMappingCompiler.RECORDS)).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/time/from");
            assertThat(problem.message()).startsWith("No record of the sample becomes an event");
        });
    }

    @Test
    void aTimeThatLeavesOutTheOffsetTheRecordWritesIsRefused() {
        final List<String> sample = List.of(
                TestMappingCompiler.fixedWidth("2024-03-04 10:00:00 +05:00", "ALICE", "TSO01", "LOGON", "GRANTED",
                        "PASSWORD OK"),
                TestMappingCompiler.fixedWidth("2024-03-04 10:05:00 +05:00", "BOB", "TSO01", "LOGOFF", "GRANTED",
                        "NORMAL END"));
        final String stripped = FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" }",
                "\"time\": { \"from\": \"substring-before($time, ' +')\" }");
        final String split = FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" }",
                "\"time\": { \"from\": \"string-join(tokenize($time, ' ')[position() lt 3], ' ')\" }");
        assertThat(stripped).contains("substring-before");
        assertThat(split).contains("tokenize");

        for (final String json : List.of(stripped, split)) {
            assertThat(validate(json, sample)).singleElement().satisfies(problem -> {
                assertThat(problem.pointer()).isEqualTo("/time/from");
                assertThat(problem.message()).contains("leaving out the offset +05:00");
            });
        }
        assertThat(validate(FIXED_WIDTH, sample)).isEmpty();
    }

    @Test
    void anOffsetAfterAFractionOrAZoneNameIsMissedNoLongerAndAWordStartingWithZIsNoOffset() {
        final String cutAtTheFraction = FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" }",
                "\"time\": { \"from\": \"substring-before($time, '.')\" }");
        final String cutAtTheZone = FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" }",
                "\"time\": { \"from\": \"substring-before($time, ' EST')\" }");
        final String cutAtTheWord = FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" }",
                "\"time\": { \"from\": \"substring-before($time, ' Zeus')\" }");
        assertThat(List.of(cutAtTheFraction, cutAtTheZone, cutAtTheWord)).allMatch(json -> json.contains("before("));

        assertThat(validate(cutAtTheFraction, twoTimes("2024-03-04T10:00:00.123+0500")))
                .singleElement().extracting(MappingProblem::message).asString()
                .contains("leaving out the offset +0500");
        assertThat(validate(cutAtTheZone, twoTimes("2024-03-04 10:00:00 EST")))
                .singleElement().extracting(MappingProblem::message).asString()
                .contains("leaving out the offset EST");
        assertThat(validate(FIXED_WIDTH, twoTimes("2024-03-04 10:00:00 EST"))).isEmpty();
        assertThat(validate(cutAtTheWord, twoTimes("2024-03-04 10:00:00 Zeus sshd"))).isEmpty();
        final String cutAtTheCount = FIXED_WIDTH.replace("\"time\": { \"from\": \"$time\" }",
                "\"time\": { \"from\": \"substring-before($time, ' -')\" }");
        assertThat(validate(cutAtTheCount, twoTimes("2024-03-04 10:00:00 -12 bytes"))).describedAs("a count")
                .isEmpty();
    }

    /// Two records whose time field is written as given, with a minute between them.
    private static List<String> twoTimes(final String time) {
        return List.of(
                TestMappingCompiler.fixedWidth(time, "ALICE", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"),
                TestMappingCompiler.fixedWidth(time.replace("10:00:00", "10:01:00"), "BOB", "TSO01", "LOGOFF",
                        "GRANTED", "NORMAL END"));
    }

    @Test
    void anExpressionThatFailsOnEveryRecordIsRefusedWithWhy() {
        final String cast = FIXED_WIDTH.replace("\"EventSource/User/Id\": \"$user\"",
                "\"EventSource/User/Id\": \"string(xs:integer($user))\"");
        final String arity = FIXED_WIDTH.replace("\"EventSource/User/Id\": \"$user\"",
                "\"EventSource/User/Id\": \"normalize-space($user, 1, 2)\"");
        assertThat(cast).contains("xs:integer");
        assertThat(arity).contains("normalize-space($user, 1, 2)");

        for (final String json : List.of(cast, arity)) {
            assertThat(validate(json, TestMappingCompiler.RECORDS)).describedAs(json)
                    .anySatisfy(problem -> {
                        assertThat(problem.pointer()).isEqualTo("/output/EventSource~1User~1Id");
                        assertThat(problem.message()).startsWith("This cannot be evaluated on any record of the "
                                                                 + "sample: ");
                    });
        }
    }

    @Test
    void anExpressionBuiltOnAStroomFunctionIsNotRefusedForFailingHere() {
        // The stand-in gives a string where record-no() gives a number when served
        final String json = FIXED_WIDTH.replace("\"values\": {", "\"values\": {\n    \"no\": \"stroom:record-no()\",\n"
                                                + "    \"n\": \"$no + 1\",")
                .replace("\"EventSource/User/Id\": \"$user\"",
                        "\"EventSource/User/Id\": \"$user\",\n    \"EventDetail/Description\": \"string($n)\"");
        assertThat(json).contains("$no + 1").contains("string($n)");

        assertThat(validate(json, TestMappingCompiler.RECORDS)).describedAs("nor taken for finding nothing")
                .isEmpty();
    }

    @Test
    void aTablesValueThatFailsOnEveryRecordIsRefused() {
        final String json = FIXED_WIDTH.replace("\"from\": \"$action\"", "\"from\": \"string(xs:integer($action))\"");
        assertThat(json).contains("xs:integer($action)");

        assertThat(validate(json, TestMappingCompiler.RECORDS)).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/tables/authAction/from");
            assertThat(problem.message()).startsWith("This cannot be evaluated on any record of the sample: ");
        });
    }

    @Test
    void anExpressionThatFailsOnSomeRecordsOnlyIsNotRefusedForIt() {
        final List<String> sample = List.of(
                TestMappingCompiler.fixedWidth("20260921091500", "123", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"),
                TestMappingCompiler.fixedWidth("20260921091538", "BOB", "TSO01", "LOGOFF", "GRANTED", "NORMAL END"));
        final String cast = FIXED_WIDTH.replace("\"EventSource/User/Id\": \"$user\"",
                "\"EventSource/User/Id\": \"string(xs:integer($user))\"");

        assertThat(validate(cast, sample)).noneSatisfy(problem -> assertThat(problem.message())
                .startsWith("This cannot be evaluated"));
    }

    @Test
    void aKindKeptFromTheMappingBeingReplacedNeedsNoRecordInThisSample() {
        // Learned from an earlier stream's CHGPASS records; this stream's sample holds none
        final String json = FIXED_WIDTH
                .replace("    \"EventDetail/Authenticate/Action\": \"$authAction\",\n", "")
                .replaceFirst("\n}\\s*$", java.util.regex.Matcher.quoteReplacement(",\n  \"kinds\": ["
                        + "{\"name\": \"signOn\", \"when\": \"$action = 'LOGON' or $action = 'LOGOFF'\", "
                        + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}, "
                        + "{\"name\": \"passwordChange\", \"when\": \"$action = 'CHGPASS'\", "
                        + "\"output\": {\"EventDetail/Authenticate/Action\": \"'ChangePassword'\"}}]\n}\n"));
        assertThat(json).contains("passwordChange")
                .doesNotContain("\"EventDetail/Authenticate/Action\": \"$authAction\",");
        final Mapping mapping = TestMappingCompiler.mapping(json);

        assertThat(validate(json, TestMappingCompiler.RECORDS)).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/kinds/1/when");
            assertThat(problem.message()).startsWith("No record of the sample is of this kind");
        });
        assertThat(MappingValidator.validate(mapping, PROFILE, AiXsltAllowList.hardCoded(), TestMappingCompiler.RECORDS,
                null, mapping)).isEmpty();
    }

    @Test
    void aKeptKindAndAValueOnlyItReadsNeedNoRecordButAChangedOneDoes() {
        final String replaced = kinds("{\"name\": \"signOn\", \"when\": \"$action = 'LOGON' or $action = 'LOGOFF'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}, "
                + "{\"name\": \"passwordChange\", \"when\": \"$action = 'CHGPASS'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"'ChangePassword'\", "
                + "\"EventDetail/Description\": \"$policy\"}}", "\"policy\": \"data[@name='policy']/@value\",");
        final Mapping mapping = TestMappingCompiler.mapping(replaced);
        final Mapping carried = mapping;

        assertThat(MappingValidator.validate(mapping, PROFILE, AiXsltAllowList.hardCoded(), TestMappingCompiler.RECORDS,
                null, carried)).describedAs("kept, with the value only it reads").isEmpty();

        final Mapping changed = TestMappingCompiler.mapping(replaced.replace("\"$policy\"", "\"$user\""));
        assertThat(MappingValidator.validate(changed, PROFILE, AiXsltAllowList.hardCoded(), TestMappingCompiler.RECORDS,
                null, carried)).anySatisfy(problem -> {
                    assertThat(problem.pointer()).isEqualTo("/kinds/1/when");
                    assertThat(problem.message()).contains("A kind kept exactly as it was");
                });
    }

    @Test
    void aKindWhoseRecordsAnEarlierKindTakesIsReportedEvenWhenKept() {
        final String replaced = kinds("{\"name\": \"signOn\", \"when\": \"$action = 'LOGON' or $action = 'LOGOFF'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}", "");
        final String broadFirst = kinds("{\"name\": \"anything\", \"when\": \"$action != ''\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}, "
                + "{\"name\": \"signOn\", \"when\": \"$action = 'LOGON' or $action = 'LOGOFF'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}", "");

        assertThat(MappingValidator.validate(TestMappingCompiler.mapping(broadFirst), PROFILE,
                AiXsltAllowList.hardCoded(), TestMappingCompiler.RECORDS, null,
                TestMappingCompiler.mapping(replaced)))
                .anySatisfy(problem -> {
                    assertThat(problem.pointer()).isEqualTo("/kinds/1/when");
                    assertThat(problem.message()).contains("kind \"anything\" comes before it and takes them");
                });
    }

    @Test
    void aSpecificKindBeforeAGeneralOneKeptInItsOrderIsNotTakenForShadowing() {
        final String json = kinds("{\"name\": \"failed\", \"when\": \"$result = 'DENIED'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}, "
                + "{\"name\": \"logon\", \"when\": \"$action = 'LOGON'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}", "");
        final List<String> denied = List.of(
                TestMappingCompiler.fixedWidth("20260921091618", "CAROL", "CICS1", "LOGON", "DENIED", "BAD PASSWORD"),
                TestMappingCompiler.fixedWidth("20260921091830", "FRANK", "BATCH1", "LOGON", "DENIED", "REVOKED"));
        final Mapping mapping = TestMappingCompiler.mapping(json);

        assertThat(MappingValidator.validate(mapping, PROFILE, AiXsltAllowList.hardCoded(), denied, null,
                mapping)).isEmpty();
    }

    @Test
    void aKeptKindMayReadItsOwnFieldInItsTestAndThroughATable() {
        final String json = kinds("{\"name\": \"signOn\", \"when\": \"$action = 'LOGON' or $action = 'LOGOFF'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}, "
                + "{\"name\": \"process\", \"when\": \"$ptype != ''\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$procAction\"}}",
                "\"ptype\": \"string(data[@name='ptype']/@value)\",")
                .replace("\"tables\": {", "\"tables\": {\n    \"procAction\": { \"from\": \"$ptype\", "
                                          + "\"rows\": { \"EXEC\": \"Logon\" } },");
        assertThat(json).contains("procAction");
        final Mapping mapping = TestMappingCompiler.mapping(json);

        assertThat(MappingValidator.validate(mapping, PROFILE, AiXsltAllowList.hardCoded(), TestMappingCompiler.RECORDS,
                null, mapping)).isEmpty();
    }

    @Test
    void aKindIsKeptOnlyWhereWhatItReadsIsUnchangedToo() {
        final String json = kinds("{\"name\": \"signOn\", \"when\": \"$action = 'LOGON' or $action = 'LOGOFF'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}, "
                + "{\"name\": \"passwordChange\", \"when\": \"$action = 'CHANGE  PASS'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"'ChangePassword'\", "
                + "\"EventDetail/Description\": \"$policy\"}}", "\"policy\": \"data[@name='policy']/@value\",");
        final Mapping carried = TestMappingCompiler.mapping(json);
        final Mapping valueChanged = TestMappingCompiler.mapping(json.replace("data[@name='policy']",
                "data[@name='nosuchfield']"));
        final Mapping literalSpacing = TestMappingCompiler.mapping(json.replace("'CHANGE  PASS'", "'CHANGE PASS'"));
        final Mapping layout = TestMappingCompiler.mapping(json.replace("$action = 'CHANGE  PASS'",
                "$action   =  'CHANGE  PASS'"));

        for (final Mapping changed : List.of(valueChanged, literalSpacing)) {
            assertThat(MappingValidator.validate(changed, PROFILE, AiXsltAllowList.hardCoded(),
                    TestMappingCompiler.RECORDS, null, carried))
                    .anySatisfy(problem -> assertThat(problem.pointer()).isEqualTo("/kinds/1/when"));
        }
        assertThat(MappingValidator.validate(layout, PROFILE, AiXsltAllowList.hardCoded(),
                TestMappingCompiler.RECORDS, null, carried)).describedAs("white space outside quotes").isEmpty();
    }

    @Test
    void aKeptKindsTableMayGainRowsButNotLoseOrChangeThem() {
        // The table is shared with the kinds the sample holds; the relearning adds the row its held record needs
        final String json = kinds("{\"name\": \"signOn\", \"when\": \"$action = 'LOGON' or $action = 'LOGOFF'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}, "
                + "{\"name\": \"passwordChange\", \"when\": \"$action = 'CHGPASS'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"'ChangePassword'\", "
                + "\"EventDetail/Description\": \"$policy\", "
                + "\"EventDetail/Authenticate/Outcome/Success\": \"$granted\"}}",
                "\"policy\": \"data[@name='policy']/@value\",");
        final Mapping replaced = TestMappingCompiler.mapping(json);
        final Mapping added = TestMappingCompiler.mapping(json.replace("\"DENIED\": \"false\"",
                "\"DENIED\": \"false\", \"LOCKED\": \"false\""));
        final Mapping changed = TestMappingCompiler.mapping(json.replace("\"DENIED\": \"false\"",
                "\"DENIED\": \"true\""));
        assertThat(added.tables().get("granted").rows()).containsKey("LOCKED");

        assertThat(MappingValidator.validate(added, PROFILE, AiXsltAllowList.hardCoded(), TestMappingCompiler.RECORDS,
                null, replaced)).isEmpty();
        assertThat(MappingValidator.validate(changed, PROFILE, AiXsltAllowList.hardCoded(),
                TestMappingCompiler.RECORDS, null, replaced)).anySatisfy(problem -> {
                    assertThat(problem.pointer()).isEqualTo("/kinds/1/when");
                    assertThat(problem.message())
                            .contains("table granted (its rows may be added to, after those it had");
                });
    }

    @Test
    void aKeptKindsContainsTableMustKeepItsRowsFirstAndInOrder() {
        final String json = kinds("{\"name\": \"signOn\", \"when\": \"$action = 'LOGON' or $action = 'LOGOFF'\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$authAction\"}}, "
                + "{\"name\": \"service\", \"when\": \"$svc != ''\", "
                + "\"output\": {\"EventDetail/Authenticate/Action\": \"$svcAction\"}}",
                "\"svc\": \"string(data[@name='svc']/@value)\",")
                .replace("\"tables\": {", "\"tables\": {\n    \"svcAction\": { \"from\": \"$svc\", "
                                          + "\"match\": \"contains\", "
                                          + "\"rows\": { \"START\": \"Logon\", \"STOP\": \"Logoff\" } },");
        final Mapping replaced = TestMappingCompiler.mapping(json);
        final Mapping appended = TestMappingCompiler.mapping(json.replace("\"STOP\": \"Logoff\" }",
                "\"STOP\": \"Logoff\", \"S\": \"Logoff\" }"));
        final Mapping before = TestMappingCompiler.mapping(json.replace("{ \"START\": \"Logon\"",
                "{ \"S\": \"Logoff\", \"START\": \"Logon\""));
        assertThat(before.tables().get("svcAction").rows().keySet()).first().isEqualTo("S");

        assertThat(MappingValidator.validate(appended, PROFILE, AiXsltAllowList.hardCoded(),
                TestMappingCompiler.RECORDS, null, replaced)).isEmpty();
        assertThat(MappingValidator.validate(before, PROFILE, AiXsltAllowList.hardCoded(),
                TestMappingCompiler.RECORDS, null, replaced)).anySatisfy(problem -> assertThat(problem.message())
                .contains("table svcAction (its rows may be added to, after those it had"));
    }

    /// The fixed-width mapping with its action written by the kinds given, and the values given added.
    private static String kinds(final String kinds, final String values) {
        return FIXED_WIDTH
                .replace("    \"EventDetail/Authenticate/Action\": \"$authAction\",\n", "")
                .replace("\"values\": {", "\"values\": {" + values)
                .replaceFirst("\n}\\s*$", java.util.regex.Matcher.quoteReplacement(",\n  \"kinds\": [" + kinds
                                                                                + "]\n}\n"));
    }

    @Test
    void sampleRecordsWithNoTimeAreReported() {
        final List<String> sample = List.of(TestMappingCompiler.RECORDS.getFirst(),
                TestMappingCompiler.fixedWidth("", "BOB", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"));

        assertThat(validate(FIXED_WIDTH, sample)).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/time/from");
            assertThat(problem.message()).startsWith("1 record(s) of the sample that become events have no time");
        });
    }

    @Test
    void timesWrittenTwoWaysInOneFieldAreRefusedWithTheWayOut() {
        // LF18H's syslog: one "time" over BSD and RFC 5424 lines. The way out it is told of must be one the
        // reader takes
        final String oneTime = TestMappingCompiler.SYSLOG
                .replace("\"time\": { \"from\": \"data[@name='time']/@value\" },\n", "")
                .replace("\"input\": \"records:2\",", "\"input\": \"records:2\", \"time\": { \"from\": "
                                                       + "\"data[@name='time']/@value\" },");

        assertThat(syslog(oneTime)).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/time");
            assertThat(problem.message()).contains("written in more than one way")
                    .contains("a kind of their own, with its own \"time\"");
        });
    }

    @Test
    void kindsThatWriteTheirTimeDifferentlyMayEachSayWhereTheirsIs() {
        assertThat(syslog(TestMappingCompiler.SYSLOG)).isEmpty();
    }

    @Test
    void aKindsTimeIsSettledFromItsOwnRecordsOnly() {
        // Were the BSD kind's time settled over every record, the RFC 5424 lines' times would be among them
        final Mapping settled = MappingValidator.settled(TestMappingCompiler.mapping(TestMappingCompiler.SYSLOG),
                TestMappingCompiler.SYSLOG_RECORDS, TestMappingCompiler.SYSLOG_RECEIVED);

        assertThat(settled.time()).isNull();
        assertThat(settled.kinds().get(0).time().pattern()).isNotEqualTo(settled.kinds().get(1).time().pattern());
    }

    @Test
    void aKindThatWritesTheTimeItsOwnTimeFillsIsRefused() {
        final String written = TestMappingCompiler.SYSLOG.replaceFirst("\"output\": \\{}",
                "\"output\": { \"EventTime/TimeCreated\": \"data[@name='time']/@value\" }");

        assertThat(syslog(written)).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/kinds/0/output/EventTime~1TimeCreated");
            assertThat(problem.message()).isEqualTo("\"time\" fills EventTime/TimeCreated. Leave this path out.");
        });
    }

    @Test
    void theSharedOutputMayNotWriteATimeAKindFills() {
        final String written = TestMappingCompiler.SYSLOG.replace("\"EventSource/System/Name\": \"'Syslog'\",",
                "\"EventSource/System/Name\": \"'Syslog'\", \"EventTime/TimeCreated\": \"'x'\",");

        assertThat(validate(written, List.of())).singleElement().satisfies(problem -> assertThat(problem.pointer())
                .isEqualTo("/output/EventTime~1TimeCreated"));
    }

    @Test
    void aMappingsTimeThatEveryKindReplacesIsRefused() {
        final String unused = TestMappingCompiler.SYSLOG.replace("\"input\": \"records:2\",",
                "\"input\": \"records:2\", \"time\": { \"from\": \"data[@name='time']/@value\" },");

        assertThat(syslog(unused)).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/time/from");
            assertThat(problem.message()).startsWith("Every kind that writes an event has a \"time\" of its own");
        });
    }

    @Test
    void aKindsRecordsWithNoTimeWhereItsOwnTimeLooksAreReportedAtTheKind() {
        final String elsewhere = TestMappingCompiler.SYSLOG.replaceFirst(
                "\"time\": \\{ \"from\": \"data\\[@name='time']/@value\" }",
                "\"time\": { \"from\": \"data[@name='stamp']/@value\" }");

        assertThat(syslog(elsewhere)).anySatisfy(problem -> {
            assertThat(problem.pointer()).isEqualTo("/kinds/0/time/from");
            assertThat(problem.message()).startsWith("2 record(s) of the sample that become events have no time");
        });
    }

    @Test
    void aKindWithNoTimeOfItsOwnUsesTheMappings() {
        // The RFC 5424 kind keeps its own; the BSD kind falls back to the mapping's, which reads BSD lines only
        final String fallBack = TestMappingCompiler.SYSLOG
                .replace("\"name\": \"bsd\",\n      \"when\": \"true()\",\n      \"time\": { \"from\": "
                         + "\"data[@name='time']/@value\" },", "\"name\": \"bsd\", \"when\": \"true()\",")
                .replace("\"input\": \"records:2\",", "\"input\": \"records:2\", \"time\": { \"from\": "
                                                       + "\"data[@name='time']/@value\" },");
        assertThat(TestMappingCompiler.mapping(fallBack).kinds().get(1).time()).isNull();

        assertThat(syslog(fallBack)).isEmpty();
        final Mapping settled = MappingValidator.settled(TestMappingCompiler.mapping(fallBack),
                TestMappingCompiler.SYSLOG_RECORDS, TestMappingCompiler.SYSLOG_RECEIVED);
        assertThat(settled.timeOf(settled.kinds().get(1))).isSameAs(settled.time());
        assertThat(settled.time().pattern()).isNotEqualTo(settled.kinds().get(0).time().pattern());
    }

    @Test
    void timesThatDoNotTellDayFromMonthAreReadDayFirstUnlessThePatternSaysOtherwise() {
        final List<String> sample = List.of(
                TestMappingCompiler.fixedWidth("01/09/2026 10:00:00", "A", "TSO01", "LOGON", "GRANTED", "OK"),
                TestMappingCompiler.fixedWidth("02/09/2026 10:00:00", "B", "TSO01", "LOGON", "GRANTED", "OK"));

        assertThat(validate(FIXED_WIDTH, sample)).isEmpty();
        assertThat(MappingValidator.settled(TestMappingCompiler.mapping(FIXED_WIDTH), sample, null).time().pattern())
                .isEqualTo("d/M/yyyy H:mm:ss");
        assertThat(MappingValidator.settled(TestMappingCompiler.mapping(FIXED_WIDTH.replace(
                "\"time\": { \"from\": \"$time\" }",
                "\"time\": { \"from\": \"$time\", \"pattern\": \"M/d/yyyy H:mm:ss\" }")), sample, null)
                .time().pattern()).isEqualTo("M/d/yyyy H:mm:ss");
    }

    @Test
    void aDataElementNeedsBothItsNameAndItsValue() {
        final String valueOnly = FIXED_WIDTH.replace("\"EventSource/User/Id\": \"$user\",",
                "\"EventSource/User/Id\": \"$user\", \"EventDetail/Authenticate/Data/@Value\": \"$terminal\",");

        assertThat(validate(valueOnly, List.of())).singleElement().satisfies(problem -> assertThat(problem.message())
                .startsWith("\"EventDetail/Authenticate/Data/@Value\" needs \"EventDetail/Authenticate/Data/@Name\""));
        assertThat(validate(valueOnly.replace("\"EventDetail/Authenticate/Data/@Value\"",
                "\"EventDetail/Authenticate/Data/@Name\": \"'terminal'\", \"EventDetail/Authenticate/Data/@Value\""),
                List.of())).isEmpty();
    }

    @Test
    void aTableThatReadsADifferentValueInEveryRecordIsTakenForFreeText() {
        final List<MappingProblem> problems = validate(freeTextTable(10), users(10));

        assertThat(problems).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/tables/who/from");
            assertThat(problem.message()).contains("Every one of the 10 records").contains("not a code");
        });
    }

    @Test
    void aSmallSampleMayHoldEachCodeOnce() {
        assertThat(validate(freeTextTable(9), users(9))).isEmpty();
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
                assertThat(problem.pointer()).isEqualTo("/output/EventSource~1User~1Id"));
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
                .contains("one element name or *, with no path, predicate or function"));
    }

    @Test
    void remainingStarIsAllowedForDataSplitterRecords() {
        final List<MappingProblem> problems = validate(FIXED_WIDTH.replace(
                "\"EventDetail/Authenticate/Outcome/Description\": \"$reason\"",
                "\"EventDetail/Description\": { \"remaining\": \"*\" }"),
                List.of());

        assertThat(problems).noneSatisfy(problem -> assertThat(problem.message()).contains("remaining"));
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
                         + "\"rows\": { \"LOGON\": \"Authenticate\" } },"),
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
              "time": { "from": "data[@name='time']/@value" },
              "output": {
                "EventSource/System/Name": "'Mainframe'",
                "EventSource/System/Environment": "'Test'",
                "EventSource/Generator": "'Sign-on log'",
                "EventSource/Device/Name": "data[@name='terminal']/@value",
                "EventSource/User/Id": "$user",
                "EventDetail/TypeId": "$action"
              },
              "kinds": [
                { "name": "logon", "when": "$action = 'LOGON'",
                  "output": { "EventDetail/Authenticate/Action": "'Logon'",
                             "EventDetail/Authenticate/User/Id": "$user" } },
                { "name": "logoff", "when": "$action = 'LOGOFF'",
                  "output": { "EventDetail/Authenticate/Action": "'Logoff'",
                             "EventDetail/Authenticate/User/Id": "$user" } }
              ]
            }
            """;

    /// The fixed-width mapping with a table on the user, with a row for each of the first `count` users.
    @Test
    void remainingFieldsAreWrittenAsTextNotIntoAnElementThatHoldsElements() {
        // The compiler joins the fields into one text, so Data (which holds Data and a Name) would be invalid;
        // "data" names the record's elements, not the event's
        final String json = FIXED_WIDTH.replace("\"EventDetail/Authenticate/Action\": \"$authAction\",",
                "\"EventDetail/Authenticate/Action\": \"$authAction\",\n"
                + "    \"EventDetail/Authenticate/Data\": { \"remaining\": \"data\" },");
        assertThat(json).contains("\"remaining\"");

        final List<MappingProblem> problems = validate(json, TestMappingCompiler.RECORDS);

        assertThat(problems).singleElement().satisfies(problem -> assertThat(problem.message())
                .contains("which holds elements, not text").contains("\"EventDetail/Description\""));
    }

    @Test
    void remainingFieldsMayBeWrittenIntoATextElement() {
        final String json = FIXED_WIDTH.replace("\"EventDetail/Authenticate/Action\": \"$authAction\",",
                "\"EventDetail/Authenticate/Action\": \"$authAction\",\n"
                + "    \"EventDetail/Description\": { \"remaining\": \"data\" },");
        assertThat(json).contains("\"remaining\"");

        assertThat(validate(json, TestMappingCompiler.RECORDS)).isEmpty();
    }

    @Test
    void aRecordPathThatAlsoMatchesElementsInsideARecordIsRefusedAlone() {
        // As "map" does in JSON, where each record's nested objects are maps too
        final String json = FIXED_WIDTH.replace("\"record\": \"record\"", "\"record\": \"*\"");
        assertThat(json).contains("\"record\": \"*\"");

        final List<MappingProblem> problems = validate(json, TestMappingCompiler.RECORDS);

        assertThat(problems).hasSize(1);
        assertThat(problems.getFirst().pointer()).isEqualTo("/record");
        assertThat(problems.getFirst().message()).contains("inside a record")
                .contains("the first record here is at \"/records\"");
    }

    @Test
    void aRecordPathAnchoredAtTheTopOfTheDocumentIsAccepted() {
        final String json = FIXED_WIDTH.replace("\"record\": \"record\"", "\"record\": \"/records/record\"");
        assertThat(json).contains("/records/record");

        assertThat(validate(json, TestMappingCompiler.RECORDS)).isEmpty();
    }

    private static String freeTextTable(final int count) {
        final StringBuilder rows = new StringBuilder();
        for (int i = 0; i < count; i++) {
            rows.append(i == 0
                    ? ""
                    : ", ").append("\"USER").append(i).append("\": \"user").append(i).append("\"");
        }
        return FIXED_WIDTH
                .replace("\"tables\": {", "\"tables\": { \"who\": { \"from\": \"$user\", \"rows\": { " + rows + " } },")
                .replace("\"EventSource/User/Id\": \"$user\"", "\"EventSource/User/Id\": \"$who\"");
    }

    /// Records with a different user each, and otherwise alike.
    private static List<String> users(final int count) {
        final List<String> records = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            records.add(TestMappingCompiler.fixedWidth("20260921091500", "USER" + i, "TSO01", "LOGON", "GRANTED",
                    "PASSWORD OK"));
        }
        return records;
    }

    private static List<MappingProblem> syslog(final String json) {
        return MappingValidator.validate(TestMappingCompiler.mapping(json), PROFILE, AiXsltAllowList.hardCoded(),
                TestMappingCompiler.SYSLOG_RECORDS, TestMappingCompiler.SYSLOG_RECEIVED);
    }

    private static List<MappingProblem> validate(final String json, final List<String> sample) {
        return MappingValidator.validate(TestMappingCompiler.mapping(json), PROFILE, AiXsltAllowList.hardCoded(),
                sample);
    }
}
