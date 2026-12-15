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

package stroom.learningflow.scoring;

import stroom.learningflow.learning.StepResult;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.LearnedUnknown;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the gaps scorer: it scores only the share of records written as marked Unknowns, and says, without
/// scoring, which fields reach no event, which result fields no event decides, and which required elements are
/// empty.
class TestGapsScorer {

    private static final String RECORDS = """
            <records xmlns="records:2">
            %s</records>""";
    private static final String EVENTS = """
            <Events xmlns="event-logging:3">
            %s</Events>""";

    @Test
    void aTranslationThatKeepsEverythingScoresOneAndSaysNothing() {
        final Score score = score(
                records(record("user", "alice", "res", "success"), record("user", "bob", "res", "success")),
                events(event("alice", "success", true, "web01"), event("bob", "success", true, "web01")))
                .orElseThrow();

        assertThat(score.type()).isEqualTo(Check.GAPS);
        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void recordsWrittenAsMarkedUnknownsLowerTheScoreByTheirShare() {
        final Score score = score(
                records(record("user", "alice"), record("user", "bob"), record("user", "carol"),
                        record("user", "dave")),
                events(event("alice", null, true, "web01"), unknown("bob", "PROCTITLE"),
                        unknown("carol", "PROCTITLE"), unknown("dave", "BPF")))
                .orElseThrow();

        assertThat(score.value()).isEqualTo(0.25);
        assertThat(messages(score)).containsExactly("3 of 4 records are written as marked Unknowns, of the kinds "
                                                    + "BPF, PROCTITLE: each is a placeholder, not a translation.");
    }

    @Test
    void aFieldWhoseValuesReachNoEventIsSaidButNotScored() {
        final Score score = score(
                records(record("user", "alice", "proto", "TCP"), record("user", "bob", "proto", "UDP")),
                events(event("alice", null, true, "web01"), event("bob", null, true, "web01")))
                .orElseThrow();

        assertThat(score.value()).isEqualTo(1.0);
        assertThat(messages(score)).containsExactly("The field proto appears in no event (2 of 2 records hold "
                                                    + "it). Where it has no element of its own, keep it in a "
                                                    + "Data element.");
    }

    @Test
    void timesAndShortValuesAreNotLookedFor() {
        final Score score = score(
                records(record("user", "alice", "at", "2026-12-10 09:15:00", "pid", "7")),
                events(event("alice", null, true, "web01")))
                .orElseThrow();

        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void aResultFieldNoEventDecidesIsSaid() {
        final Score score = score(
                records(record("user", "alice", "res", "success"), record("user", "bob", "res", "failure")),
                events(undecided("alice"), undecided("bob")))
                .orElseThrow();

        assertThat(messages(score)).contains("The field res holds 2 different values (failure, success), but no "
                                             + "event says whether its action succeeded. Where res says the "
                                             + "action failed, write <Success>false</Success> in the event's "
                                             + "Outcome.");
    }

    @Test
    void aResultFieldIsNotSoughtWhereTheEventsSayWhetherTheySucceeded() {
        final Score score = score(
                records(record("user", "alice", "outcome", "granted"), record("user", "bob", "outcome", "denied")),
                events(event("alice", null, true, "web01"), event("bob", null, false, "web01")))
                .orElseThrow();

        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void aResultFieldIsSoughtWhereNoEventSaysWhetherItSucceeded() {
        final Score score = score(
                records(record("user", "alice", "outcome", "granted"), record("user", "bob", "outcome", "granted")),
                events(undecided("alice"), undecided("bob")))
                .orElseThrow();

        assertThat(messages(score)).containsExactly("The field outcome appears in no event (2 of 2 records hold "
                                                    + "it). Where it has no element of its own, keep it in a "
                                                    + "Data element.");
    }

    @Test
    void fieldsBeyondTheFirstEightAreNamedNotOnlyCounted() {
        // LF12-11's NETFILTER drafts hid GATEWAY, GID and MARK behind "7 more fields appear in no event"
        final List<String> lost = List.of("IN", "OUT", "TOS", "PREC", "TTL", "WINDOW", "ID", "URGP", "GATEWAY",
                "GID", "MARK");
        final String[] fields = new String[lost.size() * 2 + 2];
        fields[0] = "user";
        fields[1] = "alice";
        for (int i = 0; i < lost.size(); i++) {
            fields[2 + i * 2] = lost.get(i);
            fields[3 + i * 2] = "value-" + i;
        }

        final Score score = score(records(record(fields)), events(event("alice", null, true, "web01")))
                .orElseThrow();

        assertThat(messages(score)).hasSize(9);
        assertThat(messages(score).getLast()).isEqualTo("Also in no event: GATEWAY, GID, MARK.");
    }

    @Test
    void anEmptySystemNameIsSaid() {
        final Score score = score(
                records(record("user", "alice")),
                events(event("alice", null, true, "")))
                .orElseThrow();

        assertThat(messages(score)).containsExactly("System/Name is empty in 1 of 1 events: give it a value.");
    }

    @Test
    void aParserIsNotJudged() {
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, true, "line",
                new StepResult(records(record("user", "alice")), List.of()), null, null, null, null);

        assertThat(new GapsScorer().score(null, step, null)).isEmpty();
    }

    @Test
    void outputThatIsNotMarkupIsNotJudged() {
        assertThat(score(records(record("user", "alice")), "not xml")).isEmpty();
    }

    @Test
    void aFieldIsNamedByItsNameAttributeOrItsElement() {
        assertThat(GapsScorer.nameOf("records/record/data[@name='action']/@value")).isEqualTo("action");
        assertThat(GapsScorer.nameOf("records/record/data[@key='proto']/@value")).isEqualTo("proto");
        assertThat(GapsScorer.nameOf("log/entry/user/text()")).isEqualTo("user");
        assertThat(GapsScorer.nameOf("log/entry/@host")).isEqualTo("host");
        assertThat(GapsScorer.named(Map.of("a/data[@name='x']/@value", "1")))
                .containsExactly(Map.entry("x", "1"));
    }

    @Test
    void everyValueOfAFieldHeldMoreThanOnceIsKept() {
        final Map<String, String> fields = new LinkedHashMap<>();
        fields.put("map/array/map[1]/string[@key='outcome']/text()", "success");
        fields.put("map/array/map[2]/string[@key='outcome']/text()", "failure");

        assertThat(GapsScorer.everyValue(fields))
                .containsExactly(Map.entry("outcome", List.of("success", "failure")));
        assertThat(GapsScorer.named(fields)).containsExactly(Map.entry("outcome", "success"));
    }

    @Test
    void aDocumentReadAsOneRecordIsCountedInEvents() {
        // LF12-11's RECORDS_JSON had no boundary, so the whole document was one record, and Gaps said "3 of 1
        // records are written as marked Unknowns" and "1 of 1 records hold it"
        final Score score = score(
                records(record("user", "alice", "user", "bob", "user", "carol", "proto", "TCP")),
                events(event("alice", null, true, "web01"), event("bob", null, true, "web01"),
                        unknown("carol", "LOGOUT")))
                .orElseThrow();

        assertThat(score.value()).isEqualTo(1.0 - 1.0 / 3);
        assertThat(messages(score)).containsExactly(
                "1 of 3 events are written as marked Unknowns, of the kinds LOGOUT: each is a placeholder, not a "
                + "translation.",
                "The field proto appears in no event. Where it has no element of its own, keep it in a Data "
                + "element.");
    }

    @Test
    void aResultHeldByAnyItemOfADocumentReadAsOneRecordIsSeen() {
        // Keeping only the first value of each name, LF12-11's check never saw the one failure among
        // RECORDS_JSON's logins, and missed the draft that wrote it as a success
        final Score score = score(
                records(record("user", "alice", "outcome", "success", "user", "bob", "outcome", "failure")),
                events(undecided("alice"), undecided("bob")))
                .orElseThrow();

        assertThat(messages(score)).contains("The field outcome holds 2 different values (failure, success), but "
                                             + "no event says whether its action succeeded. Where outcome says "
                                             + "the action failed, write <Success>false</Success> in the event's "
                                             + "Outcome.");
    }

    @Test
    void anEmptyEnvironmentIsRightWhereTheStreamNamesNone() {
        // LF12-11's drafts read "System/Environment is empty: give it a value", and those that obeyed wrote the
        // feed name, version 2 or Production
        final Score score = score(records(record("user", "alice")),
                events(placed("alice", "")), StreamFacts.none())
                .orElseThrow();

        assertThat(messages(score)).isEmpty();
    }

    @Test
    void anEnvironmentNeitherTheStreamNorARecordStatesIsSaidToBeInvented() {
        final Score score = score(records(record("user", "alice"), record("user", "bob")),
                events(placed("alice", "LF12-11-A-NESTED_AUDIT-EVENTS"),
                        placed("bob", "LF12-11-A-NESTED_AUDIT-EVENTS")),
                StreamFacts.none())
                .orElseThrow();

        assertThat(messages(score)).containsExactly("System/Environment is \"LF12-11-A-NESTED_AUDIT-EVENTS\" in 2 "
                + "of 2 events, which neither the stream nor a record states. Read it with "
                + "stroom:meta('Environment'), which is empty for this stream, and leave it empty where the stream "
                + "names none: never the feed name, a version or a guess.");
    }

    @Test
    void anEnvironmentARecordStatesIsNotSaid() {
        final Score score = score(records(record("user", "alice", "env", "staging")),
                events(placed("alice", "Staging")), StreamFacts.none())
                .orElseThrow();

        assertThat(messages(score)).isEmpty();
    }

    @Test
    void theStreamsEnvironmentIsAskedForWhereItIsLeftEmptyOrAnotherIsWritten() {
        final StreamFacts production = new StreamFacts(1L, "FEED", "Raw Events", null,
                Map.of("Environment", "Production"));

        assertThat(messages(score(records(record("user", "alice")), events(placed("alice", "Production")),
                production).orElseThrow())).isEmpty();
        assertThat(messages(score(records(record("user", "alice")), events(placed("alice", "")),
                production).orElseThrow()))
                .containsExactly("System/Environment is empty in 1 of 1 events, but this stream's environment is "
                                 + "\"Production\": read it with stroom:meta('Environment').");
        assertThat(messages(score(records(record("user", "alice")), events(placed("alice", "version 2")),
                production).orElseThrow()))
                .containsExactly("System/Environment is \"version 2\" in 1 of 1 events, which neither the stream "
                                 + "nor a record states. Read it with stroom:meta('Environment'), which is "
                                 + "\"Production\" for this stream.");
    }

    @Test
    void aValueIsSoughtOnlyWhenItIsLongEnoughAndNotATime() {
        assertThat(GapsScorer.sought("TCP")).isTrue();
        assertThat(GapsScorer.sought("ok")).isFalse();
        assertThat(GapsScorer.sought(null)).isFalse();
        assertThat(GapsScorer.sought("09:15:00")).isFalse();
        assertThat(GapsScorer.sought("1765358100")).isFalse();
        assertThat(GapsScorer.sought("2026-12-10T09:15:00Z")).isFalse();
    }

    @Test
    void aValueIsKeptWholeWithinAnotherOrByMostOfItsWords() {
        final GapsScorer.Written written = new GapsScorer.Written("\nlogon by alice from web01\nbob\n");

        assertThat(written.keeps("Alice")).isTrue();
        assertThat(written.keeps(" bob ")).isTrue();
        assertThat(written.keeps("alice logon attempt")).isTrue();
        assertThat(written.keeps("carol")).isFalse();
        assertThat(written.keeps("carol attempt denied")).isFalse();
    }

    private static Optional<Score> score(final String records, final String events) {
        return score(records, events, null);
    }

    private static Optional<Score> score(final String records, final String events, final StreamFacts facts) {
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, false, records,
                new StepResult(events, List.of()), null, null, facts, null);
        return new GapsScorer().score(null, step, null);
    }

    private static List<String> messages(final Score score) {
        return score.diagnostics().stream().map(StoredError::getMessage).toList();
    }

    private static String records(final String... records) {
        return RECORDS.formatted(String.join("", records));
    }

    private static String record(final String... namesAndValues) {
        final StringBuilder record = new StringBuilder("<record>");
        for (int i = 0; i < namesAndValues.length; i += 2) {
            record.append("<data name=\"").append(namesAndValues[i]).append("\" value=\"")
                    .append(namesAndValues[i + 1]).append("\"/>");
        }
        return record.append("</record>\n").toString();
    }

    private static String events(final String... events) {
        return EVENTS.formatted(String.join("", events));
    }

    private static String event(final String user, final String result, final boolean success,
                                final String system) {
        return "<Event><EventSource><System><Name>" + system + "</Name></System><User><Id>" + user
               + "</Id></User></EventSource><EventDetail><Authenticate><Outcome><Success>" + success
               + "</Success>" + (result == null
                       ? ""
                       : "<Description>" + result + "</Description>")
               + "</Outcome></Authenticate></EventDetail></Event>\n";
    }

    private static String placed(final String user, final String environment) {
        return "<Event><EventSource><System><Name>web01</Name><Environment>" + environment
               + "</Environment></System><User><Id>" + user + "</Id></User></EventSource><EventDetail>"
               + "<Authenticate><Outcome><Success>true</Success></Outcome></Authenticate></EventDetail></Event>\n";
    }

    private static String undecided(final String user) {
        return "<Event><EventSource><System><Name>web01</Name></System><User><Id>" + user
               + "</Id></User></EventSource><EventDetail><Authenticate><Action>Logon</Action></Authenticate>"
               + "</EventDetail></Event>\n";
    }

    private static String unknown(final String user, final String kind) {
        return "<Event><EventSource><System><Name>web01</Name></System><User><Id>" + user
               + "</Id></User></EventSource><EventDetail><TypeId>" + kind + "</TypeId><Unknown><Data Name=\""
               + LearnedUnknown.MARKER + "\" Value=\"" + kind + "\"/></Unknown></EventDetail></Event>\n";
    }
}
