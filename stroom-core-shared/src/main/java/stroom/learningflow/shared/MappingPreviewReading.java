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

import java.util.Objects;

/// What one part of a mapping read from one record: a value's result, a table's code and the row it
/// matched, or the time as the record writes it.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingPreviewReading {

    @JsonProperty
    private final String key;
    @JsonProperty
    private final String value;
    @JsonProperty
    private final String input;
    @JsonProperty
    private final String row;

    /// @param key   The part's key: `value:…`, `table:…` or `time` ([MappingKeys]).
    /// @param value What the part gave: the value, the table's meaning, or the time as written; null where
    ///              it gave nothing, or could not be read here.
    /// @param input For a table, the code it read; null for the other parts.
    /// @param row   For a table, the key of the row the code matched; null where no row matched, and for
    ///              the other parts.
    @JsonCreator
    public MappingPreviewReading(@JsonProperty("key") final String key,
                                 @JsonProperty("value") final String value,
                                 @JsonProperty("input") final String input,
                                 @JsonProperty("row") final String row) {
        this.key = key;
        this.value = value;
        this.input = input;
        this.row = row;
    }

    /// @return The part's key: `value:…`, `table:…` or `time` ([MappingKeys]).
    public String getKey() {
        return key;
    }

    /// @return What the part gave: the value, the table's meaning, or the time as written; null where
    ///         it gave nothing, or could not be read here.
    public String getValue() {
        return value;
    }

    /// @return For a table, the code it read; null for the other parts.
    public String getInput() {
        return input;
    }

    /// @return For a table, the key of the row the code matched; null where no row matched, and for
    ///         the other parts.
    public String getRow() {
        return row;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingPreviewReading that = (MappingPreviewReading) o;
        return Objects.equals(key, that.key)
               && Objects.equals(value, that.value)
               && Objects.equals(input, that.input)
               && Objects.equals(row, that.row);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, value, input, row);
    }

    @Override
    public String toString() {
        return key + "=" + value + (row == null
                ? ""
                : " (" + row + ")");
    }
}
