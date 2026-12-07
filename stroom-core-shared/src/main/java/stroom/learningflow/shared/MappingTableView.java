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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/// One table of a learned mapping, as the review screen shows it: the value it reads, how its rows are
/// matched, and its rows in the order the model wrote them. A table has no "otherwise": a value no row
/// matches makes the record unexpected. Its key is [MappingKeys#table].
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingTableView {

    @JsonProperty
    private final String name;
    @JsonProperty
    private final String from;
    @JsonProperty
    private final Match match;
    @JsonProperty
    private final List<MappingRowView> rows;

    /// @param name  The table's name, without the `$`.
    /// @param from  The value the table reads, as XPath, usually a `$value`.
    /// @param match How a row is matched against the value; null is read as [Match#EQUALS].
    /// @param rows  The rows, in order; for [Match#CONTAINS] the first row that matches wins.
    @JsonCreator
    public MappingTableView(@JsonProperty("name") final String name,
                            @JsonProperty("from") final String from,
                            @JsonProperty("match") final Match match,
                            @JsonProperty("rows") final List<MappingRowView> rows) {
        this.name = name;
        this.from = from;
        this.match = Objects.requireNonNullElse(match, Match.EQUALS);
        this.rows = rows == null
                ? List.of()
                : List.copyOf(rows);
    }

    /// @return The table's name, without the `$`.
    public String getName() {
        return name;
    }

    /// @return The value the table reads, as XPath.
    public String getFrom() {
        return from;
    }

    /// @return How a row is matched against the value.
    public Match getMatch() {
        return match;
    }

    /// @return The rows, in order.
    public List<MappingRowView> getRows() {
        return rows;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingTableView that = (MappingTableView) o;
        return Objects.equals(name, that.name)
               && Objects.equals(from, that.from)
               && match == that.match
               && Objects.equals(rows, that.rows);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, from, match, rows);
    }

    @Override
    public String toString() {
        return "$" + name + " from " + from + " (" + match + ") " + rows;
    }


    // --------------------------------------------------------------------------------


    /// How a table's rows are matched against the value it reads.
    public enum Match {
        /// The value equals the row's code.
        EQUALS,
        /// The value contains the row's code; an empty code matches an empty value only.
        CONTAINS
    }
}
