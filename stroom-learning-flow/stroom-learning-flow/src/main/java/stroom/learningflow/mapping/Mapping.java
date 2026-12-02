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

/// A learned mapping: what a model writes in place of a stylesheet, and what [MappingCompiler] turns into
/// one.
///
/// A mapping is a small structure around XPath. Its values are XPath expressions over one record, its
/// tables translate a value's codes into what the event should say, and its event says which event-logging
/// path each value goes to. The structure exists so that every decision the translation makes is a table
/// with a stated `otherwise`, which a person can read and a check can test. Everything else is XPath, the
/// language the model already writes well.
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
/// @param unmatched What a record no kind matches becomes: always a skip. Null where there are no kinds.
public record Mapping(Input input,
                      String record,
                      Map<String, String> values,
                      Map<String, Table> tables,
                      Map<String, Slot> event,
                      List<Kind> kinds,
                      Fallback unmatched) {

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


    /// A table: a value's codes, what each one means, and what anything else means.
    ///
    /// @param from      The value the table reads, as XPath, usually a `$value`.
    /// @param match     How a row is matched against it.
    /// @param rows      Each code, and what the table gives for it, in order. For `contains` the first row
    ///                  whose code the value contains wins.
    /// @param otherwise What the table gives for any value no row matches. Required: this is the decision
    ///                  the learning runs showed a translation makes silently.
    public record Table(String from, Match match, Map<String, String> rows, Fallback otherwise) {

        public Table {
            Objects.requireNonNull(from);
            Objects.requireNonNull(match);
            Objects.requireNonNull(otherwise);
            rows = Collections.unmodifiableMap(new LinkedHashMap<>(rows));
        }
    }


    // --------------------------------------------------------------------------------


    /// How a table's rows are matched.
    public enum Match {
        /// The value equals the row's code.
        EQUALS,
        /// The value contains the row's code.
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
    public record Kind(String name, String when, Map<String, Slot> event, String skip) {

        public Kind {
            Objects.requireNonNull(name);
            Objects.requireNonNull(when);
            event = Collections.unmodifiableMap(new LinkedHashMap<>(event));
        }

        /// @return Whether the kind's records are skipped rather than becoming events.
        public boolean skips() {
            return skip != null;
        }
    }


    // --------------------------------------------------------------------------------


    /// What a table gives for a value none of its rows match: either the record is skipped, with a reason,
    /// or the table gives a stated value.
    ///
    /// @param skip  The reason the record is skipped, or null where the table gives a value instead.
    /// @param value The value the table gives, or null where the record is skipped.
    public record Fallback(String skip, String value) {

        public Fallback {
            if ((skip == null) == (value == null)) {
                throw new IllegalArgumentException("A fallback either skips or gives a value");
            }
        }

        /// @param reason Why a record with a value no row matches is skipped.
        /// @return The fallback.
        public static Fallback skip(final String reason) {
            return new Fallback(reason, null);
        }

        /// @param value What the table gives for a value no row matches.
        /// @return The fallback.
        public static Fallback value(final String value) {
            return new Fallback(null, value);
        }

        /// @return Whether a value no row matches skips the record.
        public boolean skips() {
            return skip != null;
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
