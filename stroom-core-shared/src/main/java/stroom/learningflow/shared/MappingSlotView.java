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

/// One output slot of a learned mapping: an event-logging path, and what it holds. It holds either an XPath
/// expression or the record's fields not used anywhere else, never both. Its key is [MappingKeys#slot], which
/// also needs the kind the slot belongs to.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingSlotView {

    @JsonProperty
    private final String path;
    @JsonProperty
    private final String expression;
    @JsonProperty
    private final String remaining;

    /// @param path       The event-logging path, e.g. `EventDetail/Authenticate/Action`; it may hold
    ///                   `{$table}` or end in `@Attribute`.
    /// @param expression The XPath expression the slot holds; null where it holds the remaining fields.
    /// @param remaining  The element whose fields not used elsewhere the slot lists (`data` for `records:2`);
    ///                   null where it holds an expression.
    @JsonCreator
    public MappingSlotView(@JsonProperty("path") final String path,
                           @JsonProperty("expression") final String expression,
                           @JsonProperty("remaining") final String remaining) {
        this.path = path;
        this.expression = expression;
        this.remaining = remaining;
    }

    /// @param path       The event-logging path.
    /// @param expression The XPath expression the slot holds.
    /// @return A slot holding the expression.
    public static MappingSlotView of(final String path, final String expression) {
        return new MappingSlotView(path, expression, null);
    }

    /// @param path    The event-logging path.
    /// @param element The element whose fields not used elsewhere the slot lists.
    /// @return A slot holding the remaining fields.
    public static MappingSlotView remaining(final String path, final String element) {
        return new MappingSlotView(path, null, element);
    }

    /// @return The event-logging path.
    public String getPath() {
        return path;
    }

    /// @return The XPath expression; null where the slot holds the remaining fields.
    public String getExpression() {
        return expression;
    }

    /// @return The element whose remaining fields the slot lists; null where it holds an expression.
    public String getRemaining() {
        return remaining;
    }

    /// Not named as a getter, so that it is not written to JSON as a second `remaining`.
    ///
    /// @return Whether the slot holds the record's fields not used anywhere else.
    public boolean holdsRemaining() {
        return remaining != null;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingSlotView that = (MappingSlotView) o;
        return Objects.equals(path, that.path)
               && Objects.equals(expression, that.expression)
               && Objects.equals(remaining, that.remaining);
    }

    @Override
    public int hashCode() {
        return Objects.hash(path, expression, remaining);
    }

    @Override
    public String toString() {
        return path + " = " + (remaining == null
                ? expression
                : "remaining fields of " + remaining);
    }
}
