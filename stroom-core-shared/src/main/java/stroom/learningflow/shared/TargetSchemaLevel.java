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
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/// What a Learning Flow's target schema allows at one path within a record, read from its XSD on the server
/// because the client cannot read one: the elements a record may be, which a path starts from, and what may be
/// at the path, a level at a time.
@JsonInclude(Include.NON_NULL)
public class TargetSchemaLevel {

    @JsonProperty
    private final List<String> records;
    @JsonProperty
    private final List<TargetSchemaNode> children;

    /// @param records  The elements a record may be, e.g. `[Event]`.
    /// @param children What may be at the path, in schema order, elements before attributes.
    @JsonCreator
    public TargetSchemaLevel(@JsonProperty("records") final List<String> records,
                             @JsonProperty("children") final List<TargetSchemaNode> children) {
        this.records = records == null
                ? List.of()
                : List.copyOf(records);
        this.children = children == null
                ? List.of()
                : List.copyOf(children);
    }

    /// @return The elements a record may be, e.g. `[Event]`.
    public List<String> getRecords() {
        return records;
    }

    /// @return What may be at the path, in schema order, elements before attributes.
    public List<TargetSchemaNode> getChildren() {
        return children;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final TargetSchemaLevel that = (TargetSchemaLevel) o;
        return Objects.equals(records, that.records) && Objects.equals(children, that.children);
    }

    @Override
    public int hashCode() {
        return Objects.hash(records, children);
    }

    @Override
    public String toString() {
        return "TargetSchemaLevel{records=" + records + ", children=" + children + '}';
    }
}
