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
                .isEqualTo("Record 1, event 2 (grouping), blocking: One SSH login written as two logons.");
        assertThat(reply.objections().get(1).line()).isEqualTo("Record 7 (lost): The record made no event.");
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
                .isEqualTo("Whole translation (records 2, 1) (outcome), blocking: No event says a logon failed.");
        assertThat(reply.objections().get(1).line())
                .isEqualTo("Record 1, event 1 (also records 7) (lost): The port is lost.");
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
}
