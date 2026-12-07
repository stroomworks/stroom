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

/// One named value of a learned mapping, as the review screen shows it: an XPath expression read once per
/// record and used elsewhere as `$name`. Its key is [MappingKeys#value].
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingValueView {

    @JsonProperty
    private final String name;
    @JsonProperty
    private final String expression;

    /// @param name       The value's name, without the `$`.
    /// @param expression The XPath expression, as the model wrote it.
    @JsonCreator
    public MappingValueView(@JsonProperty("name") final String name,
                            @JsonProperty("expression") final String expression) {
        this.name = name;
        this.expression = expression;
    }

    /// @return The value's name, without the `$`.
    public String getName() {
        return name;
    }

    /// @return The XPath expression, as the model wrote it.
    public String getExpression() {
        return expression;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingValueView that = (MappingValueView) o;
        return Objects.equals(name, that.name)
               && Objects.equals(expression, that.expression);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, expression);
    }

    @Override
    public String toString() {
        return "$" + name + " = " + expression;
    }
}
