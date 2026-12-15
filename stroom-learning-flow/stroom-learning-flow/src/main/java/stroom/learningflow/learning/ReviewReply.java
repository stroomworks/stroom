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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/// A model's reply to a [Question.Review], read: whether it passed the candidate, what it said to the person
/// approving it, and its objections.
///
/// An objection is kept only if it points at something the model was shown: a record shown, and either one
/// of that record's events or event 0, the record as a whole; or record 0, the translation as a whole. It may
/// list the records it applies to, of which those not shown are left out of the list rather than the objection
/// dropped, since one fault seen in many records is best given once. One that points elsewhere, has a category not
/// in [#CATEGORIES] or says nothing is dropped and counted, since an objection that cannot be found in what
/// was shown cannot be checked by the person reading it. What the model wrote is cut to [#LONGEST]
/// characters an item, and at most [#MOST_OBJECTIONS] objections are kept, the blocking ones first.
///
/// The candidate fails only where the model said so *and* at least one blocking objection was kept: a fail
/// with nothing left to block it is a pass with comments.
///
/// @param verdictFail Whether the model's verdict was "fail".
/// @param summary     What it said to the person approving the candidate; empty where it said nothing.
/// @param objections  The objections kept, in the order it gave them.
/// @param dropped     How many objections were dropped, for either reason.
/// @param beyondCap   How many of those were dropped only because [#MOST_OBJECTIONS] were already kept.
public record ReviewReply(boolean verdictFail,
                          String summary,
                          List<Objection> objections,
                          int dropped,
                          int beyondCap) {

    /// The categories an objection may have.
    public static final Set<String> CATEGORIES = Set.of("meaning", "lost", "invented", "outcome", "grouping",
            "other");
    /// The category of an objection that one thing that happened is written as several events.
    public static final String GROUPING = "grouping";
    /// Each category in plain words, as a person approving the translation reads it; "other" says nothing.
    static final Map<String, String> KINDS = Map.of("meaning", "wrong meaning", "lost", "detail lost",
            "invented", "invented", "outcome", "outcome", "grouping", "grouping", "other", "");
    /// The most characters kept of the summary or of an objection's text.
    public static final int LONGEST = 300;
    /// The most objections kept.
    public static final int MOST_OBJECTIONS = 20;
    /// The record number an objection about the translation as a whole names.
    public static final int WHOLE = 0;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CUT = "…";

    public ReviewReply {
        objections = List.copyOf(objections);
    }

    /// Reads a reply.
    ///
    /// @param reply  The reply, verbatim; it may be fenced or have words around the object.
    /// @param events How many events each record shown became, by its number in the stream.
    /// @return The reply read, or why it could not be.
    public static Read read(final String reply, final Map<Integer, Integer> events) {
        final String text = reply == null
                ? ""
                : reply;
        final int open = text.indexOf('{');
        final int close = text.lastIndexOf('}');
        if (open < 0 || close < open) {
            return Read.problem("The reply holds no JSON object. Reply with one JSON object and nothing else.");
        }
        final JsonNode root;
        try {
            root = MAPPER.readTree(text.substring(open, close + 1));
        } catch (final JsonProcessingException e) {
            return Read.problem("The reply is not valid JSON: " + e.getOriginalMessage()
                                + ". Reply with one JSON object and nothing else.");
        }
        if (root == null || !root.isObject()) {
            return Read.problem("The reply is not a JSON object. Reply with one JSON object and nothing else.");
        }
        final JsonNode verdict = root.get("verdict");
        final String said = verdict == null || !verdict.isTextual()
                ? ""
                : verdict.asText().strip().toLowerCase(Locale.ROOT);
        if (!"pass".equals(said) && !"fail".equals(said)) {
            return Read.problem("The reply's \"verdict\" must be \"pass\" or \"fail\".");
        }
        final JsonNode objectionsNode = root.get("objections");
        if (objectionsNode != null && !objectionsNode.isNull() && !objectionsNode.isArray()) {
            return Read.problem("The reply's \"objections\" must be a list, empty where there are none.");
        }
        final List<Objection> valid = new ArrayList<>();
        int dropped = 0;
        if (objectionsNode != null && objectionsNode.isArray()) {
            for (final JsonNode node : objectionsNode) {
                final Objection objection = objection(node, events);
                if (objection == null) {
                    dropped++;
                } else {
                    valid.add(objection);
                }
            }
        }
        final List<Objection> kept = capped(valid);
        final int beyondCap = valid.size() - kept.size();
        return new Read(new ReviewReply("fail".equals(said), cut(text(root.get("summary"))), kept,
                dropped + beyondCap, beyondCap), null);
    }

    /// @return Whether the candidate fails the review: the model said so, and at least one of its blocking
    ///         objections was kept.
    public boolean fails() {
        return verdictFail && objections.stream().anyMatch(Objection::blocking);
    }

    /// @return The blocking objections kept.
    public List<Objection> blocking() {
        return objections.stream().filter(Objection::blocking).toList();
    }

    /// Whether a blocking objection says that one thing that happened is written as several events, where the
    /// parser cut it into several records: a "grouping" objection that names two records or more, each of
    /// which made at most one event. A translation reads one record at a time, so it cannot join them; only
    /// the parser can. In run LF12-14-E the review of AUDITD Standard and Strict objected so to a parser that
    /// split the log one line to a record, where an auditd event is every line with the same serial, and the
    /// objection went to the translation, which could only declare lines skipped. A grouping objection that
    /// names a record which made several events is the translation's to put right, as when it writes an event
    /// for each line of a block the parser kept whole.
    ///
    /// @param events How many events each record shown became, by its number in the stream.
    /// @return True where the parser cut a thing that happened apart.
    public boolean cutApart(final Map<Integer, Integer> events) {
        return blocking().stream()
                .filter(objection -> GROUPING.equals(objection.category()))
                .anyMatch(objection -> eachMadeOneAtMost(objection, events));
    }

    // Whether the objection names two records or more, and each made one event or none. Where it names one,
    // nothing says where the rest of the thing that happened lies, and asking the parser again costs a round
    private static boolean eachMadeOneAtMost(final Objection objection, final Map<Integer, Integer> events) {
        final List<Integer> named = new ArrayList<>(objection.records());
        if (objection.record() != WHOLE) {
            named.add(objection.record());
        }
        return named.size() > 1
               && named.stream().allMatch(record -> events.getOrDefault(record, 0) <= 1);
    }

    // An objection, or null where it points at nothing shown, has an unknown category or says nothing
    private static Objection objection(final JsonNode node, final Map<Integer, Integer> events) {
        if (node == null || !node.isObject()) {
            return null;
        }
        final JsonNode record = node.get("record");
        final JsonNode event = node.get("event");
        if (record == null || !record.canConvertToInt() || !record.isIntegralNumber()) {
            return null;
        }
        // Record 0 is the translation as a whole, which has no events of its own
        final Integer made = record.asInt() == WHOLE
                ? Integer.valueOf(0)
                : events.get(record.asInt());
        if (made == null) {
            return null;
        }
        final int eventNumber = event == null || event.isNull()
                ? 0
                : event.isIntegralNumber()
                        ? event.asInt()
                        : -1;
        if (eventNumber < 0 || eventNumber > made) {
            return null;
        }
        final List<Integer> records = new ArrayList<>();
        final JsonNode listed = node.get("records");
        if (listed != null && listed.isArray()) {
            for (final JsonNode each : listed) {
                if (each.isIntegralNumber() && events.containsKey(each.asInt()) && each.asInt() != record.asInt()
                    && !records.contains(each.asInt())) {
                    records.add(each.asInt());
                }
            }
        }
        final String category = text(node.get("category")).strip().toLowerCase(Locale.ROOT);
        if (!CATEGORIES.contains(category)) {
            return null;
        }
        final String said = cut(text(node.get("text")));
        if (said.isEmpty()) {
            return null;
        }
        final JsonNode blocking = node.get("blocking");
        return new Objection(record.asInt(), eventNumber, category, blocking != null && blocking.asBoolean(),
                said, records);
    }

    private static String text(final JsonNode node) {
        return node == null || !node.isTextual()
                ? ""
                : node.asText();
    }

    /// At most [#MOST_OBJECTIONS] of the objections, in the order they were given. The blocking ones are
    /// kept first, so that a fail never reads as a pass because its blocking objections came after many
    /// comments.
    private static List<Objection> capped(final List<Objection> objections) {
        if (objections.size() <= MOST_OBJECTIONS) {
            return objections;
        }
        final Set<Objection> chosen = Collections.newSetFromMap(new IdentityHashMap<>());
        objections.stream()
                .filter(Objection::blocking)
                .limit(MOST_OBJECTIONS)
                .forEach(chosen::add);
        objections.stream()
                .filter(objection -> !objection.blocking())
                .limit(MOST_OBJECTIONS - chosen.size())
                .forEach(chosen::add);
        return objections.stream()
                .filter(chosen::contains)
                .toList();
    }

    // Collapsed onto one line and cut to the longest kept
    private static String cut(final String text) {
        final String line = text.strip().replaceAll("\\s+", " ");
        if (line.length() <= LONGEST) {
            return line;
        }
        int end = LONGEST - CUT.length();
        // A character outside the Basic Multilingual Plane, such as an emoji, is two chars: it is kept whole
        // or left out, never cut in half
        if (Character.isHighSurrogate(line.charAt(end - 1))) {
            end--;
        }
        return line.substring(0, end) + CUT;
    }


    // --------------------------------------------------------------------------------


    /// One objection the model made and that was kept.
    ///
    /// @param record   The record it is about, numbered as the stream numbers it; [#WHOLE] for the translation
    ///                 as a whole.
    /// @param event    The event of that record it is about, from 1; 0 for the record as a whole.
    /// @param category What kind of fault it is, one of [#CATEGORIES].
    /// @param blocking Whether the model said it should stop the translation being used.
    /// @param text     What the model said is wrong.
    /// @param records  The other records shown it applies to, in the order given; empty where it named none.
    public record Objection(int record, int event, String category, boolean blocking, String text,
                            List<Integer> records) {

        public Objection {
            records = List.copyOf(records);
        }

        /// An objection about one record, or one event of it, alone.
        public Objection(final int record, final int event, final String category, final boolean blocking,
                         final String text) {
            this(record, event, category, blocking, text, List.of());
        }

        /// The objection as one line, for a person or a model to read on its own: where it points, what kind of
        /// fault it is, and what the model said, e.g. "Records 5, 11 and 20 (detail lost): …". Whether it is
        /// blocking is left to whoever shows it.
        ///
        /// @return The line.
        public String line() {
            final String about = about();
            return Character.toUpperCase(about.charAt(0)) + about.substring(1) + ": " + text;
        }

        /// Where the objection points and what kind of fault it is, in plain words. An event is named only
        /// where it is not a record's first, since most records make one event.
        ///
        /// @return E.g. "record 3, event 2 (wrong meaning)", "records 5, 11 and 20 (detail lost)" or "the
        ///         whole translation, seen in records 6 and 7 (outcome)".
        public String about() {
            final String event = this.event > 1
                    ? "event " + this.event
                    : null;
            final String where;
            if (record == WHOLE) {
                where = records.isEmpty()
                        ? "the whole translation"
                        : "the whole translation, seen in " + numbered(records);
            } else if (records.isEmpty()) {
                where = "record " + record + (event == null
                        ? ""
                        : ", " + event);
            } else {
                final List<String> named = new ArrayList<>();
                named.add(record + (event == null
                        ? ""
                        : " (" + event + ")"));
                records.forEach(each -> named.add(String.valueOf(each)));
                where = "records " + listed(named);
            }
            final String kind = KINDS.getOrDefault(category, "");
            return kind.isEmpty()
                    ? where
                    : where + " (" + kind + ")";
        }

        // "record 6" or "records 6 and 7"
        private static String numbered(final List<Integer> numbers) {
            return (numbers.size() == 1
                    ? "record "
                    : "records ") + listed(numbers.stream().map(String::valueOf).toList());
        }

        // "6", "6 and 7" or "6, 7 and 9"
        private static String listed(final List<String> items) {
            if (items.size() == 1) {
                return items.get(0);
            }
            return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.get(items.size() - 1);
        }
    }


    // --------------------------------------------------------------------------------


    /// A reply read, or why it could not be.
    ///
    /// @param reply   The reply, where it could be read; otherwise null.
    /// @param problem What was wrong with it, where it could not be; otherwise null.
    public record Read(ReviewReply reply, String problem) {

        /// A reply that could not be read.
        ///
        /// @param problem What was wrong with it, as the model is told when it is asked again.
        /// @return The reading.
        static Read problem(final String problem) {
            return new Read(null, problem);
        }
    }
}
