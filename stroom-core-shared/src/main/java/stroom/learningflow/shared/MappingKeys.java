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

package stroom.learningflow.shared;

import java.util.Objects;

/// The keys that name each part of a learned mapping and each field of its records, so that the review
/// screen can link what a person clicks in one pane to the parts it reads and is read by in the others.
///
/// The server writes keys into what it sends (which part reads which, and which part wrote each element of
/// an event), and the screen makes the same keys from the [MappingView] it shows. Both make them here, so
/// they cannot disagree.
///
/// | Part | Key |
/// |---|---|
/// | A field of the record | `field:<path>` |
/// | A value | `value:<name>` |
/// | A table | `table:<name>` |
/// | A row of a table | `row:<table>:<code>` |
/// | The time | `time` |
/// | A kind | `kind:<name>` |
/// | An output slot | `slot:<kind>:<path>`, or `slot:*:<path>` for the part every kind shares |
///
/// Names of tables and kinds can't hold a colon (they become XSLT variables and skip reasons), so a key is
/// split at its first colons and a code, a path or a field may hold any character. This class uses no
/// regular expressions, so that it compiles for the browser.
public final class MappingKeys {

    /// The key of the mapping's time.
    public static final String TIME = "time";
    /// What a slot key holds in place of a kind's name for the part of the event every kind shares.
    public static final String SHARED = "*";

    private static final char SEPARATOR = ':';

    private MappingKeys() {
    }

    /// @param path The field's path in the record, as step 2 of the live preview names it.
    /// @return The key of that field of the record.
    public static String field(final String path) {
        return Part.FIELD.prefix + Objects.requireNonNull(path);
    }

    /// @param name The value's name, without the `$`.
    /// @return The key of the value.
    public static String value(final String name) {
        return Part.VALUE.prefix + name(name);
    }

    /// @param name The table's name, without the `$`.
    /// @return The key of the table.
    public static String table(final String name) {
        return Part.TABLE.prefix + name(name);
    }

    /// @param table The table's name, without the `$`.
    /// @param code  The row's code, which may be empty and may hold any character.
    /// @return The key of the row.
    public static String row(final String table, final String code) {
        return Part.ROW.prefix + name(table) + SEPARATOR + Objects.requireNonNull(code);
    }

    /// @param name The kind's name.
    /// @return The key of the kind.
    public static String kind(final String name) {
        return Part.KIND.prefix + name(name);
    }

    /// @param kind The name of the kind the slot belongs to; null for the part of the event every kind
    ///             shares, or where the mapping has no kinds.
    /// @param path The slot's event-logging path, which may hold `{$table}` or end in `@Attribute`.
    /// @return The key of the slot.
    public static String slot(final String kind, final String path) {
        return Part.SLOT.prefix
               + (kind == null
                ? SHARED
                : name(kind))
               + SEPARATOR + Objects.requireNonNull(path);
    }

    /// Reads a key back into its parts.
    ///
    /// @param key A key made by this class.
    /// @return What the key names.
    /// @throws IllegalArgumentException If it is not a key this class makes.
    public static Key parse(final String key) {
        if (key == null) {
            throw new IllegalArgumentException("No key");
        }
        if (TIME.equals(key)) {
            return new Key(Part.TIME, null, null);
        }
        for (final Part part : Part.values()) {
            if (part.prefix != null && key.startsWith(part.prefix)) {
                final String rest = key.substring(part.prefix.length());
                return switch (part) {
                    case ROW -> split(part, rest, key, false);
                    case SLOT -> split(part, rest, key, true);
                    case FIELD -> new Key(part, rest, null);
                    default -> new Key(part, nameIn(rest, key), null);
                };
            }
        }
        throw new IllegalArgumentException("Not a mapping key: " + key);
    }

    private static Key split(final Part part, final String rest, final String key, final boolean shared) {
        final int at = rest.indexOf(SEPARATOR);
        if (at < 0) {
            throw new IllegalArgumentException("Not a mapping key: " + key);
        }
        final String name = rest.substring(0, at);
        return new Key(part,
                shared && SHARED.equals(name)
                        ? null
                        : nameIn(name, key),
                rest.substring(at + 1));
    }

    private static String nameIn(final String name, final String key) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Not a mapping key: " + key);
        }
        return name;
    }

    private static String name(final String name) {
        Objects.requireNonNull(name);
        if (name.isEmpty() || name.indexOf(SEPARATOR) >= 0 || SHARED.equals(name)) {
            throw new IllegalArgumentException("\"" + name + "\" cannot name a part of a mapping");
        }
        return name;
    }


    // --------------------------------------------------------------------------------


    /// What a key names.
    public enum Part {
        /// A field of the record.
        FIELD("field:"),
        /// A named value.
        VALUE("value:"),
        /// A table.
        TABLE("table:"),
        /// A row of a table.
        ROW("row:"),
        /// The time.
        TIME(null),
        /// A kind of record.
        KIND("kind:"),
        /// An output slot.
        SLOT("slot:");

        private final String prefix;

        Part(final String prefix) {
            this.prefix = prefix;
        }
    }


    // --------------------------------------------------------------------------------


    /// A key read back into its parts.
    public static final class Key {

        private final Part part;
        private final String name;
        private final String detail;

        private Key(final Part part, final String name, final String detail) {
            this.part = part;
            this.name = name;
            this.detail = detail;
        }

        /// @return What the key names.
        public Part getPart() {
            return part;
        }

        /// @return The field's path, or the name of the value, table, kind, or the table a row is in, or the
        ///         kind a slot belongs to; null for the time, and for a slot every kind shares.
        public String getName() {
            return name;
        }

        /// @return A row's code or a slot's path; null for the other parts.
        public String getDetail() {
            return detail;
        }

        @Override
        public boolean equals(final Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || getClass() != o.getClass()) {
                return false;
            }
            final Key that = (Key) o;
            return part == that.part
                   && Objects.equals(name, that.name)
                   && Objects.equals(detail, that.detail);
        }

        @Override
        public int hashCode() {
            return Objects.hash(part, name, detail);
        }

        @Override
        public String toString() {
            return part + "{" + name + (detail == null
                    ? ""
                    : ", " + detail) + "}";
        }
    }
}
