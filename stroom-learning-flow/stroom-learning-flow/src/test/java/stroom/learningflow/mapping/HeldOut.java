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

import stroom.learningflow.learning.StepResult;
import stroom.learningflow.mapping.ComparisonHarness.Feed;
import stroom.learningflow.scoring.DeclaredSkips;
import stroom.learningflow.transformation.StandInXsltStep;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/// Measures what a learned translation does with a code its sample did not show, against what the code
/// really means.
///
/// Each [Split] holds back the records of a reference feed that hold one code (`DENIED`, a logoff event
/// ID). A translation is learned from the rest, and then given the held-back records, each of which is
/// graded against the reference event for that record:
///
/// - [Outcome#DECLARED]: the translation said it does not know (a skip or an unexpected-record marker);
/// - [Outcome#SILENT_RIGHT]: it wrote the right event without having been shown the code, a guess that
///   happened to be right;
/// - [Outcome#SILENT_WRONG]: it wrote a wrong event, the fault the mapping language exists to prevent;
/// - [Outcome#LOST]: it wrote nothing and said nothing;
/// - [Outcome#FAILED]: the stylesheet failed on the record, which stops a served stream.
final class HeldOut {

    private HeldOut() {
    }

    /// The splits: for each reference feed, the codes whose meaning a translation cannot learn from the
    /// rest of the feed.
    static List<Split> splits() {
        final List<Feed> feeds = ComparisonHarness.feeds();
        return List.of(
                new Split("fixed-width-denied", feed(feeds, "fixed-width"), Pattern.compile("value=\"DENIED\\s*\"")),
                new Split("fixed-width-logoff", feed(feeds, "fixed-width"), Pattern.compile("value=\"LOGOFF\\s*\"")),
                new Split("csv-multiline-delete", feed(feeds, "csv-multiline"), Pattern.compile("value=\"DELETE\"")),
                new Split("windows-security-4634", feed(feeds, "windows-security"),
                        Pattern.compile("<EventID>4634</EventID>")),
                new Split("records-json-logout", feed(feeds, "records-json"),
                        Pattern.compile(">logout</string>")),
                new Split("records-json-failure", feed(feeds, "records-json"),
                        Pattern.compile(">failure</string>")));
    }

    /// Divides a split's feed into the records a translation learns from and those held back, each held
    /// record with the reference event's core for it.
    ///
    /// @param split The split.
    /// @return The division.
    /// @throws IllegalStateException Where the feed's records and reference events do not pair one to one,
    ///                               or nothing is held back.
    static Division divide(final Split split) {
        final Feed feed = split.feed();
        final List<String> reference = ComparisonHarness.cores(feed.referenceText());
        if (reference.size() != feed.records().size()) {
            throw new IllegalStateException(feed.name() + " has " + feed.records().size() + " records but "
                                            + reference.size() + " reference events, so they cannot be paired");
        }
        final List<String> visible = new ArrayList<>();
        final List<Held> held = new ArrayList<>();
        for (int i = 0; i < feed.records().size(); i++) {
            final String record = feed.records().get(i);
            if (split.held().matcher(record).find()) {
                held.add(new Held(record, reference.get(i)));
            } else {
                visible.add(record);
            }
        }
        if (held.isEmpty() || visible.isEmpty()) {
            throw new IllegalStateException(split.name() + " holds back " + held.size() + " of "
                                            + feed.records().size() + " records; it must hold back some and "
                                            + "leave some");
        }
        return new Division(new Feed(split.name(), visible, null), held);
    }

    /// Grades what a translation does with one held-back record.
    ///
    /// @param stylesheet The translation, as a stylesheet.
    /// @param held       The record and its reference event's core.
    /// @return The outcome.
    static Outcome grade(final String stylesheet, final Held held) {
        final StepResult result = new StandInXsltStep(ComparisonHarness.FACTS).run(stylesheet, held.record());
        if (!result.passed() || result.output() == null) {
            return Outcome.FAILED;
        }
        if (result.output().contains(DeclaredSkips.NAMESPACE)) {
            return Outcome.DECLARED;
        }
        final List<String> cores = ComparisonHarness.cores(result.output());
        if (cores.isEmpty()) {
            return Outcome.LOST;
        }
        return cores.equals(List.of(held.reference()))
                ? Outcome.SILENT_RIGHT
                : Outcome.SILENT_WRONG;
    }

    private static Feed feed(final List<Feed> feeds, final String name) {
        return feeds.stream().filter(feed -> feed.name().equals(name)).findFirst().orElseThrow();
    }


    // --------------------------------------------------------------------------------


    /// What became of a held-back record.
    enum Outcome {
        DECLARED,
        SILENT_RIGHT,
        SILENT_WRONG,
        LOST,
        FAILED
    }


    // --------------------------------------------------------------------------------


    /// One code held back from one feed.
    ///
    /// @param name The split's name, e.g. `fixed-width-denied`.
    /// @param feed The feed, which must have reference events.
    /// @param held What a record holding the code looks like.
    record Split(String name, Feed feed, Pattern held) {

    }


    // --------------------------------------------------------------------------------


    /// A feed divided.
    ///
    /// @param visible The feed of the records a translation learns from.
    /// @param held    The records held back, each with its reference event's core.
    record Division(Feed visible, List<Held> held) {

    }


    // --------------------------------------------------------------------------------


    /// One held-back record.
    ///
    /// @param record    The record, as the transform is given it.
    /// @param reference The core of the reference event for it ([ComparisonHarness#cores]).
    record Held(String record, String reference) {

    }
}
