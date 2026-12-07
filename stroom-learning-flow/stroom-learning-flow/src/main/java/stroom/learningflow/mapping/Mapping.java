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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/// A learned mapping: what a model writes in place of a stylesheet, and what [MappingCompiler] turns into
/// one.
///
/// A mapping is a small structure around XPath. Its values are XPath expressions over one record, its
/// tables translate a value's codes into what the event should say, and its event says which event-logging
/// path each value goes to. The structure exists so that every decision the translation makes is a table,
/// which a person can read and a check can test. Everything else is XPath, the language the model already
/// writes well.
///
/// A mapping describes only what its sample showed. A value no row of a table matches, or a record no kind
/// matches, is *unexpected*: the compiled stylesheet marks the record so ([MappingCompiler]), and serving
/// holds the stream and relearns with it, instead of guessing.
///
/// The maps keep the order the model wrote them in, so that the compiled stylesheet and the review view
/// follow the mapping.
///
/// @param input  What the records are: `records:2` (Data Splitter output), `json` (JSON as XML), or `xml`
///               followed by the default namespace of native XML, e.g. `xml urn:example:audit:1`.
/// @param record The element that is one record, as an XSLT match pattern, e.g. `record`.
/// @param values Named XPath expressions, each read once per record and used elsewhere as `$name`.
/// @param tables    Named tables, each used elsewhere as `$name` like a value.
/// @param event     The event each record becomes, or, where there are kinds, the part of it every kind
///                  shares: event-logging paths, and what each one holds.
/// @param kinds     The kinds of record, tried in order, each adding its own part of the event or declaring
///                  its records skipped; empty where every record becomes the same shape of event.
/// @param time      Where each record's time is, for `EventTime/TimeCreated`; null where the mapping says
///                  nothing of it. How the time is written is worked out from the sample ([TimeForms]), not
///                  said by the model, unless the sample cannot settle it. A kind may have a time of its own,
///                  which its records use instead ([Kind#time]).
public record Mapping(Input input,
                      String record,
                      Map<String, String> values,
                      Map<String, Table> tables,
                      Map<String, Slot> event,
                      List<Kind> kinds,
                      Time time) {

    public Mapping {
        Objects.requireNonNull(input);
        Objects.requireNonNull(record);
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        tables = Collections.unmodifiableMap(new LinkedHashMap<>(tables));
        event = Collections.unmodifiableMap(new LinkedHashMap<>(event));
        kinds = List.copyOf(kinds);
    }

    /// Creates a mapping with no kinds, whose every record becomes the same shape of event.
    public Mapping(final Input input,
                   final String record,
                   final Map<String, String> values,
                   final Map<String, Table> tables,
                   final Map<String, Slot> event) {
        this(input, record, values, tables, event, List.of(), null);
    }

    /// The path in the event that [#time] fills.
    public static final String TIME_PATH = "EventTime/TimeCreated";
    /// A string literal in an expression, in either kind of quotes.
    private static final Pattern QUOTED = Pattern.compile("'[^']*'|\"[^\"]*\"");

    /// @param time The time, with how it is written settled.
    /// @return This mapping with that time.
    public Mapping withTime(final Time time) {
        return new Mapping(input, record, values, tables, event, kinds, time);
    }

    /// @param kinds The kinds, their times settled.
    /// @return This mapping with those kinds.
    public Mapping withKinds(final List<Kind> kinds) {
        return new Mapping(input, record, values, tables, event, kinds, time);
    }

    /// The time a kind's records are read with: the kind's own, or where it has none, the mapping's.
    ///
    /// @param kind A kind of this mapping, or null where there are none.
    /// @return The time, or null where neither the kind nor the mapping has one.
    public Time timeOf(final Kind kind) {
        return kind != null && kind.time() != null
                ? kind.time()
                : time;
    }

    /// @return Whether the mapping or any of its kinds says where a record's time is.
    public boolean hasTime() {
        return time != null || kinds.stream().anyMatch(kind -> kind.time() != null);
    }

    /// Every path of the event a kind's records become: the shared part, then the kind's own.
    ///
    /// @param kind A kind of this mapping, or null where there are none.
    /// @return The paths and what each holds.
    public Map<String, Slot> eventOf(final Kind kind) {
        final Map<String, Slot> all = new LinkedHashMap<>(event);
        if (kind != null) {
            all.putAll(kind.event());
        }
        return all;
    }


    // --------------------------------------------------------------------------------


    /// What a mapping's records are.
    ///
    /// @param kind      Which of the three kinds of input.
    /// @param namespace The records' default element namespace: `records:2`, the XSL JSON namespace, or the
    ///                  native XML's own (empty for none).
    public record Input(InputKind kind, String namespace) {

        /// The namespace Stroom's Data Splitter writes records in.
        public static final String RECORDS = "records:2";
        /// The namespace Stroom's JSON parser writes JSON in.
        public static final String JSON = "http://www.w3.org/2013/XSL/json";

        public Input {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(namespace);
        }
    }


    // --------------------------------------------------------------------------------


    /// The three kinds of record a mapping reads.
    public enum InputKind {
        RECORDS,
        JSON,
        XML
    }


    // --------------------------------------------------------------------------------


    /// A table: a value's codes, and what each one means. A value no row matches is unexpected.
    ///
    /// @param from  The value the table reads, as XPath, usually a `$value`.
    /// @param match How a row is matched against it.
    /// @param rows  Each code, and what the table gives for it, in order. For `contains` the first row whose
    ///              code the value contains wins.
    public record Table(String from, Match match, Map<String, String> rows) {

        public Table {
            Objects.requireNonNull(from);
            Objects.requireNonNull(match);
            rows = Collections.unmodifiableMap(new LinkedHashMap<>(rows));
        }
    }


    /// Whether an event uses a table or value, as `$name` in an expression or `{$name}` in a path. A `$name`
    /// inside a quoted string is text, not a use.
    ///
    /// @param event An event's paths and what each holds.
    /// @param name  The table's or value's name.
    /// @return True if any path or expression refers to it.
    public static boolean refersTo(final Map<String, Slot> event, final String name) {
        final Pattern reference = Pattern.compile("\\$" + Pattern.quote(name) + "(?![\\w.-])");
        for (final Map.Entry<String, Slot> slot : event.entrySet()) {
            if (reference.matcher(slot.getKey()).find()
                || (!slot.getValue().isRemaining()
                    && reference.matcher(QUOTED.matcher(slot.getValue().expression()).replaceAll("''")).find())) {
                return true;
            }
        }
        return false;
    }

    /// Whether a value matches a `contains` row's code. An empty code matches an empty value only, since
    /// every value contains the empty string, and a row meant for records whose field is empty would
    /// otherwise give every value, seen or not, that row's meaning.
    ///
    /// @param value The value the table reads.
    /// @param code  The row's code.
    /// @return True if the row matches.
    public static boolean containsCode(final String value, final String code) {
        return code.isEmpty()
                ? value.isEmpty()
                : value.contains(code);
    }


    // --------------------------------------------------------------------------------


    /// How a table's rows are matched.
    public enum Match {
        /// The value equals the row's code.
        EQUALS,
        /// The value contains the row's code; an empty code matches an empty value only.
        CONTAINS
    }


    // --------------------------------------------------------------------------------


    /// A kind of record: a test that picks out its records, and either the part of the event they become
    /// or the reason they are skipped.
    ///
    /// @param name  The kind's name, for the reader and for skip reasons.
    /// @param when  An XPath test over one record. This is where a comparison with a code belongs.
    /// @param event The kind's own part of the event; empty where the kind is skipped.
    /// @param skip  Why the kind's records are skipped, or null where they become events.
    /// @param time  Where the kind's records hold their time, used for them in place of the mapping's, so
    ///              that records which write their time differently (a syslog's BSD and RFC 5424 lines)
    ///              can each say where theirs is and have its form settled from their own times; null where
    ///              the kind's records use the mapping's time.
    public record Kind(String name, String when, Map<String, Slot> event, String skip, Time time) {

        public Kind {
            Objects.requireNonNull(name);
            Objects.requireNonNull(when);
            event = Collections.unmodifiableMap(new LinkedHashMap<>(event));
        }

        /// A kind whose records use the mapping's time.
        ///
        /// @param name  The kind's name.
        /// @param when  The test that picks out its records.
        /// @param event The kind's own part of the event.
        /// @param skip  Why its records are skipped, or null.
        public Kind(final String name, final String when, final Map<String, Slot> event, final String skip) {
            this(name, when, event, skip, null);
        }

        /// @param settled The kind's own time, its form settled.
        /// @return This kind with that time.
        public Kind withTime(final Time settled) {
            return new Kind(name, when, event, skip, settled);
        }

        /// @return Whether the kind's records are skipped rather than becoming events.
        public boolean skips() {
            return skip != null;
        }
    }


    // --------------------------------------------------------------------------------


    /// Where a record's time is, and how it is written.
    ///
    /// @param from    An XPath expression that selects the time, exactly as written, or joins its parts where
    ///                they are held apart (a date field and a time field). It may not change the time.
    /// @param pattern How the time is written, as one of the forms [TimeForms] knows; null until it is worked
    ///                out from the sample, or where the model chose one of the forms it was offered.
    /// @param to      The path of the element the time goes in, or null for [Mapping#TIME_PATH],
    ///                event-logging's `EventTime/TimeCreated`.
    public record Time(String from, String pattern, String to) {

        public Time {
            Objects.requireNonNull(from);
        }

        /// A time going in event-logging's `EventTime/TimeCreated`.
        ///
        /// @param from    The field that holds the time.
        /// @param pattern The form the time is written in, or null where it is not yet settled.
        public Time(final String from, final String pattern) {
            this(from, pattern, null);
        }

        /// @return The path of the element the time goes in.
        public String path() {
            return to == null
                    ? TIME_PATH
                    : to;
        }

        /// @param settled The form the time is written in.
        /// @return This time, its form settled.
        public Time withPattern(final String settled) {
            return new Time(from, settled, to);
        }
    }


    // --------------------------------------------------------------------------------


    /// What one event-logging path holds: an XPath expression, or the record's fields not used anywhere else.
    ///
    /// @param expression The XPath, or null for remaining fields.
    /// @param remaining  For remaining fields, the element whose fields are listed (`data` for
    ///                   `records:2`); null for an expression.
    public record Slot(String expression, String remaining) {

        public Slot {
            if ((expression == null) == (remaining == null)) {
                throw new IllegalArgumentException("A slot holds either an expression or the remaining fields");
            }
        }

        /// @param expression An XPath expression.
        /// @return A slot holding it.
        public static Slot of(final String expression) {
            return new Slot(expression, null);
        }

        /// @param element The element whose fields are listed.
        /// @return A slot holding the fields not used elsewhere.
        public static Slot remaining(final String element) {
            return new Slot(null, element);
        }

        /// @return Whether this slot holds the remaining fields.
        public boolean isRemaining() {
            return remaining != null;
        }
    }
}
