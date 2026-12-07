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

/// One link in a learned mapping's lineage: the part named by `to` reads the part named by `from`, or, for a
/// table and its rows and a kind and its slots, holds it. Both ends are [MappingKeys]. Following the links
/// forward from a field of a record leads to the slots of the event it ends up in; following them back
/// from a slot leads to the fields it came from.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingEdge {

    @JsonProperty
    private final String from;
    @JsonProperty
    private final String to;

    /// @param from The key of the part that is read.
    /// @param to   The key of the part that reads it.
    @JsonCreator
    public MappingEdge(@JsonProperty("from") final String from,
                       @JsonProperty("to") final String to) {
        this.from = from;
        this.to = to;
    }

    /// @return The key of the part that is read.
    public String getFrom() {
        return from;
    }

    /// @return The key of the part that reads it.
    public String getTo() {
        return to;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingEdge that = (MappingEdge) o;
        return Objects.equals(from, that.from)
               && Objects.equals(to, that.to);
    }

    @Override
    public int hashCode() {
        return Objects.hash(from, to);
    }

    @Override
    public String toString() {
        return from + " → " + to;
    }
}
