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

package stroom.learningflow.learning;

import stroom.learningflow.learning.ReviewReply.Objection;
import stroom.learningflow.learning.ReviewReply.Read;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TestReviewReply {

    /// Record 1 made two events, record 2 one, and record 7, from outside the sample, none.
    private static final Map<Integer, Integer> EVENTS = Map.of(1, 2, 2, 1, 7, 0);

    @Test
    void aWellFormedReplyIsRead() {
        final Read read = ReviewReply.read("""
                ```json
                {"verdict": "fail", "summary": "Logons are right; one logon is written twice.",
                 "objections": [
                   {"record": 1, "event": 2, "category": "grouping", "blocking": true,
                    "text": "One SSH login written as two logons."},
                   {"record": 7, "event": 0, "category": "lost", "blocking": false,
                    "text": "The record made no event."}]}
                ```""", EVENTS);

        assertThat(read.problem()).isNull();
        final ReviewReply reply = read.reply();
        assertThat(reply.summary()).isEqualTo("Logons are right; one logon is written twice.");
        assertThat(reply.objections()).containsExactly(
                new Objection(1, 2, "grouping", true, "One SSH login written as two logons."),
                new Objection(7, 0, "lost", false, "The record made no event."));
        assertThat(reply.dropped()).isZero();
        assertThat(reply.fails()).isTrue();
        assertThat(reply.blocking()).hasSize(1);
        assertThat(reply.objections().get(0).line())
                .isEqualTo("Record 1, event 2 (grouping): One SSH login written as two logons.");
        assertThat(reply.objections().get(1).line()).isEqualTo("Record 7 (detail lost): The record made no event.");
    }

    @Test
    void anObjectionToTheWholeTranslationIsRecordZeroAndNamesTheRecordsShown() {
        final Read read = ReviewReply.read("""
                {"verdict": "fail", "summary": "Failures are lost.", "objections": [
                  {"record": 0, "event": 0, "category": "outcome", "blocking": true, "records": [2, 1, 2, 3],
                   "text": "No event says a logon failed."},
                  {"record": 1, "event": 1, "category": "lost", "blocking": false, "records": [1, 7],
                   "text": "The port is lost."}]}""", EVENTS);

        final ReviewReply reply = read.reply();
        assertThat(reply.dropped()).isZero();
        assertThat(reply.objections())
                .describedAs("only records shown are named, once each, and never the objection's own record")
                .containsExactly(
                        new Objection(0, 0, "outcome", true, "No event says a logon failed.", List.of(2, 1)),
                        new Objection(1, 1, "lost", false, "The port is lost.", List.of(7)));
        assertThat(reply.objections().get(0).line())
                .isEqualTo("The whole translation, seen in records 2 and 1 (outcome): No event says a logon "
                           + "failed.");
        assertThat(reply.objections().get(1).line())
                .describedAs("a record's first event is not named, since most records make one")
                .isEqualTo("Records 1 and 7 (detail lost): The port is lost.");
    }

    @Test
    void anObjectionToTheWholeTranslationAboutOneOfItsEventsIsDropped() {
        final Read read = ReviewReply.read("""
                {"verdict": "fail", "objections": [
                  {"record": 0, "event": 1, "category": "outcome", "blocking": true, "text": "no such event"}]}""",
                EVENTS);

        assertThat(read.reply().objections()).isEmpty();
        assertThat(read.reply().dropped()).isEqualTo(1);
    }

    @Test
    void anObjectionToWhatWasNotShownIsDroppedAndCounted() {
        final Read read = ReviewReply.read("""
                {"verdict": "fail", "summary": "", "objections": [
                  {"record": 3, "event": 1, "category": "meaning", "blocking": true, "text": "not shown"},
                  {"record": 2, "event": 2, "category": "meaning", "blocking": true, "text": "no such event"},
                  {"record": 7, "event": 1, "category": "meaning", "blocking": true, "text": "made none"},
                  {"record": 2, "event": -1, "category": "meaning", "blocking": true, "text": "negative"},
                  {"record": "2", "event": 1, "category": "meaning", "blocking": true, "text": "a string"},
                  {"record": 2, "event": 1, "category": "spelling", "blocking": true, "text": "unknown"},
                  {"record": 2, "event": 1, "category": "meaning", "blocking": true, "text": "  "},
                  "not an object"]}""", EVENTS);

        final ReviewReply reply = read.reply();
        assertThat(reply.objections()).isEmpty();
        assertThat(reply.dropped()).isEqualTo(8);
        assertThat(reply.fails())
                .describedAs("a fail with no blocking objection left is a pass with comments")
                .isFalse();
    }

    @Test
    void aFailWithOnlyObjectionsThatDoNotBlockIsAPass() {
        final Read read = ReviewReply.read("""
                {"verdict": "FAIL", "objections": [
                  {"record": 2, "event": 1, "category": "Other", "text": "A matter of style."}]}""", EVENTS);

        assertThat(read.reply().fails()).isFalse();
        assertThat(read.reply().objections()).containsExactly(
                new Objection(2, 1, "other", false, "A matter of style."));
        assertThat(read.reply().summary()).isEmpty();
    }

    @Test
    void aPassWithABlockingObjectionStaysAPass() {
        final Read read = ReviewReply.read("""
                {"verdict": "pass", "objections": [
                  {"record": 2, "event": 1, "category": "outcome", "blocking": true, "text": "No outcome."}]}""",
                EVENTS);

        assertThat(read.reply().fails()).isFalse();
        assertThat(read.reply().blocking()).hasSize(1);
    }

    @Test
    void whatTheModelWroteIsPutOnOneLineAndCut() {
        final String longText = "word ".repeat(100);
        final Read read = ReviewReply.read("{\"verdict\": \"pass\", \"summary\": \"First line.\\n\\nSecond.\", "
                                           + "\"objections\": [{\"record\": 1, \"event\": 1, \"category\": "
                                           + "\"meaning\", \"text\": \"" + longText + "\"}]}", EVENTS);

        assertThat(read.reply().summary()).isEqualTo("First line. Second.");
        final String text = read.reply().objections().get(0).text();
        assertThat(text).hasSize(ReviewReply.LONGEST).endsWith("…");
    }

    @Test
    void atMostTwentyObjectionsAreKept() {
        final StringBuilder objections = new StringBuilder();
        for (int i = 0; i < 25; i++) {
            objections.append(i == 0
                    ? ""
                    : ",").append("{\"record\": 1, \"event\": 1, \"category\": \"meaning\", \"text\": \"n")
                    .append(i).append("\"}");
        }
        final Read read = ReviewReply.read("{\"verdict\": \"pass\", \"objections\": [" + objections + "]}",
                EVENTS);

        assertThat(read.reply().objections()).hasSize(ReviewReply.MOST_OBJECTIONS);
        assertThat(read.reply().dropped()).isEqualTo(5);
    }

    @Test
    void aBlockingObjectionAfterTwentyCommentsIsKeptAndTheFailStands() {
        // Twenty-two comments, then the one objection that blocks: the cap keeps it, in its place, so a fail
        // is not read as a pass for want of room
        final StringBuilder objections = new StringBuilder();
        for (int i = 0; i < 22; i++) {
            objections.append("{\"record\": 1, \"event\": 1, \"category\": \"other\", \"text\": \"c")
                    .append(i).append("\"},");
        }
        objections.append("{\"record\": 2, \"event\": 1, \"category\": \"meaning\", \"blocking\": true, "
                          + "\"text\": \"Denied is written as success.\"}");
        final Read read = ReviewReply.read("{\"verdict\": \"fail\", \"objections\": [" + objections + "]}",
                EVENTS);

        assertThat(read.reply().fails()).isTrue();
        assertThat(read.reply().objections()).hasSize(ReviewReply.MOST_OBJECTIONS);
        assertThat(read.reply().objections().getLast().text()).isEqualTo("Denied is written as success.");
        assertThat(read.reply().objections().getFirst().text()).isEqualTo("c0");
        assertThat(read.reply().dropped()).isEqualTo(3);
    }

    @Test
    void aCutNeverSplitsACharacter() {
        // An emoji is two chars; one that would be cut in half by the limit is left out whole
        final String text = "a".repeat(ReviewReply.LONGEST - 2) + Character.toString(0x1F600).repeat(10);
        final Read read = ReviewReply.read("{\"verdict\": \"pass\", \"summary\": \"" + text + "\"}", EVENTS);

        final String summary = read.reply().summary();
        assertThat(summary).endsWith("…");
        assertThat(Character.isHighSurrogate(summary.charAt(summary.length() - 2))).isFalse();
        assertThat(summary.length()).isLessThanOrEqualTo(ReviewReply.LONGEST);
    }

    @Test
    void aReplyThatCannotBeReadSaysWhy() {
        assertThat(ReviewReply.read("It looks fine to me.", EVENTS).problem())
                .isEqualTo("The reply holds no JSON object. Reply with one JSON object and nothing else.");
        assertThat(ReviewReply.read(null, EVENTS).problem()).startsWith("The reply holds no JSON object");
        assertThat(ReviewReply.read("{\"verdict\": pass}", EVENTS).problem())
                .startsWith("The reply is not valid JSON: ");
        assertThat(ReviewReply.read("{\"verdict\": \"maybe\"}", EVENTS).problem())
                .isEqualTo("The reply's \"verdict\" must be \"pass\" or \"fail\".");
        assertThat(ReviewReply.read("{\"summary\": \"fine\"}", EVENTS).problem())
                .isEqualTo("The reply's \"verdict\" must be \"pass\" or \"fail\".");
        assertThat(ReviewReply.read("{\"verdict\": \"pass\", \"objections\": {}}", EVENTS).problem())
                .isEqualTo("The reply's \"objections\" must be a list, empty where there are none.");
        assertThat(ReviewReply.read("{\"verdict\": \"pass\", \"objections\": null}", EVENTS).reply())
                .isNotNull();
    }

    @Test
    void anObjectionSaysWhereItPointsInPlainWords() {
        assertThat(new Objection(5, 1, "lost", true, "Bytes dropped.", List.of(11, 20, 22, 23)).line())
                .describedAs("the records listed in full, as a person reads them")
                .isEqualTo("Records 5, 11, 20, 22 and 23 (detail lost): Bytes dropped.");
        assertThat(new Objection(5, 2, "meaning", false, "Wrong action.", List.of(9)).about())
                .describedAs("an event other than a record's first is named")
                .isEqualTo("records 5 (event 2) and 9 (wrong meaning)");
        assertThat(new Objection(4, 0, "other", false, "Check the device name.").line())
                .describedAs("other says nothing")
                .isEqualTo("Record 4: Check the device name.");
        assertThat(new Objection(0, 0, "outcome", true, "No outcome.", List.of(6)).about())
                .isEqualTo("the whole translation, seen in record 6 (outcome)");
        assertThat(new Objection(0, 0, "invented", true, "A host is invented.").about())
                .isEqualTo("the whole translation (invented)");
        assertThat(ReviewReply.CATEGORIES)
                .describedAs("every category has plain words")
                .allSatisfy(category -> assertThat(ReviewReply.KINDS).containsKey(category));
    }

    @Test
    void aGroupingObjectionOverRecordsThatEachMadeOneEventSaysTheParserCutThemApart() {
        // Run LF12-14-E's AUDITD Standard: one execve's SYSCALL, EXECVE and CWD lines, records 3 to 5, each
        // made one event, or none once the CWD line was declared skipped
        final Map<Integer, Integer> events = Map.of(3, 1, 4, 1, 5, 0, 6, 1);
        final ReviewReply reply = new ReviewReply(true, "", List.of(new Objection(3, 1, "grouping", true,
                "One execve is written as three events.", List.of(4, 5))), 0, 0);

        assertThat(reply.cutApart(events)).isTrue();
        assertThat(new ReviewReply(true, "", List.of(new Objection(0, 0, "grouping", true,
                "Each login is written as two events.", List.of(3, 4))), 0, 0).cutApart(events))
                .describedAs("about the translation as a whole, seen in records that each made one event")
                .isTrue();
    }

    @Test
    void aGroupingObjectionOverARecordThatMadeSeveralEventsIsTheTranslations() {
        // Run LF12-14-E's AUDITD_AUSEARCH Lenient: the parser kept a block of six lines whole, and the
        // translation wrote an event for each line
        final Map<Integer, Integer> events = Map.of(22, 6, 23, 1, 25, 4);

        assertThat(new ReviewReply(true, "", List.of(new Objection(22, 1, "grouping", true,
                "One command is written as six events.", List.of(25))), 0, 0).cutApart(events)).isFalse();
        assertThat(new ReviewReply(true, "", List.of(new Objection(0, 0, "grouping", true,
                "Lines of one block become events of their own.")), 0, 0).cutApart(events))
                .describedAs("names no record at all")
                .isFalse();
        assertThat(new ReviewReply(true, "", List.of(new Objection(23, 1, "grouping", true,
                "One login is written as two events.")), 0, 0).cutApart(events))
                .describedAs("names one record, which made one event: where the rest lies is not said")
                .isFalse();
    }

    @Test
    void onlyABlockingGroupingObjectionSaysRecordsWereCutApart() {
        final Map<Integer, Integer> events = Map.of(3, 1, 4, 1);

        assertThat(new ReviewReply(true, "", List.of(new Objection(3, 1, "grouping", false,
                "Consider whether these are one login.", List.of(4))), 0, 0).cutApart(events))
                .describedAs("not blocking")
                .isFalse();
        assertThat(new ReviewReply(true, "", List.of(new Objection(3, 1, "meaning", true,
                "The action is wrong.", List.of(4))), 0, 0).cutApart(events))
                .describedAs("not grouping")
                .isFalse();
    }
}
