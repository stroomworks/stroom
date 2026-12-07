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

/// A record of a learned mapping's preview with some of its values changed, to be run through the translation
/// as the preview's own records were, so that a person reviewing it can see what it does with values the
/// sample didn't hold.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingTryRequest {

    @JsonProperty
    private final Integer number;
    @JsonProperty
    private final String parsed;
    @JsonProperty
    private final List<MappingPreviewField> fields;

    /// @param number The number in the stream of the record it was copied from.
    /// @param parsed The record as the preview gave it ([MappingPreviewRecord#getParsed]).
    /// @param fields The fields to change, each by its name, with its new value; a field left out keeps its
    ///               value.
    @JsonCreator
    public MappingTryRequest(@JsonProperty("number") final Integer number,
                             @JsonProperty("parsed") final String parsed,
                             @JsonProperty("fields") final List<MappingPreviewField> fields) {
        this.number = number;
        this.parsed = parsed;
        this.fields = fields == null
                ? List.of()
                : List.copyOf(fields);
    }

    /// @return The number in the stream of the record it was copied from.
    public Integer getNumber() {
        return number;
    }

    /// @return The record as the preview gave it.
    public String getParsed() {
        return parsed;
    }

    /// @return The fields to change, each by its name, with its new value.
    public List<MappingPreviewField> getFields() {
        return fields;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingTryRequest that = (MappingTryRequest) o;
        return Objects.equals(number, that.number)
               && Objects.equals(parsed, that.parsed)
               && Objects.equals(fields, that.fields);
    }

    @Override
    public int hashCode() {
        return Objects.hash(number, parsed, fields);
    }

    @Override
    public String toString() {
        return "#" + number + " " + fields;
    }
}
