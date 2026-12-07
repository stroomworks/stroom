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

/// One field of a record as the review screen shows it: its name, as the lineage names it, its value, and
/// where it is in the record as received, where that can be found. Its key is [MappingKeys#field].
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingPreviewField {

    @JsonProperty
    private final String name;
    @JsonProperty
    private final String value;
    @JsonProperty
    private final Integer start;
    @JsonProperty
    private final Integer end;

    /// @param name  The field's name, e.g. `result` or `EventData/Data[@Name='LogonType']`.
    /// @param value The field's value in the parsed record.
    /// @param start Where the value starts in the record as received, as a character offset; null where
    ///              it can't be found there.
    /// @param end   Where the value ends in the record as received, exclusive; null where it can't be found.
    @JsonCreator
    public MappingPreviewField(@JsonProperty("name") final String name,
                               @JsonProperty("value") final String value,
                               @JsonProperty("start") final Integer start,
                               @JsonProperty("end") final Integer end) {
        this.name = name;
        this.value = value;
        this.start = start;
        this.end = end;
    }

    /// @return The field's name, e.g. `result` or `EventData/Data[@Name='LogonType']`.
    public String getName() {
        return name;
    }

    /// @return The field's value in the parsed record.
    public String getValue() {
        return value;
    }

    /// @return Where the value starts in the record as received, as a character offset; null where
    ///         it can't be found there.
    public Integer getStart() {
        return start;
    }

    /// @return Where the value ends in the record as received, exclusive; null where it can't be found.
    public Integer getEnd() {
        return end;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingPreviewField that = (MappingPreviewField) o;
        return Objects.equals(name, that.name)
               && Objects.equals(value, that.value)
               && Objects.equals(start, that.start)
               && Objects.equals(end, that.end);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, value, start, end);
    }

    @Override
    public String toString() {
        return name + "=" + value;
    }
}
