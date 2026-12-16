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

import java.util.Objects;

/// One element or attribute a Learning Flow's target schema allows at a path within a record, as the path
/// picker offers it: whether a path may end at it (it holds text), whether a path may go on through it (it
/// holds elements or attributes of its own), and whether its text is a date and time.
@JsonInclude(Include.NON_NULL)
public class TargetSchemaNode {

    @JsonProperty
    private final String name;
    @JsonProperty
    private final boolean attribute;
    @JsonProperty
    private final boolean text;
    @JsonProperty
    private final boolean holds;
    @JsonProperty
    private final boolean dateTime;
    @JsonProperty
    private final String documentation;

    /// @param name          Its local name, without the `@` an attribute's step begins with.
    /// @param attribute     Whether it is an attribute.
    /// @param text          Whether it may hold text.
    /// @param holds         Whether it may hold elements or attributes of its own.
    /// @param dateTime      Whether its text is a date and time.
    /// @param documentation What the schema says about it, or null where it says nothing.
    @JsonCreator
    public TargetSchemaNode(@JsonProperty("name") final String name,
                            @JsonProperty("attribute") final Boolean attribute,
                            @JsonProperty("text") final Boolean text,
                            @JsonProperty("holds") final Boolean holds,
                            @JsonProperty("dateTime") final Boolean dateTime,
                            @JsonProperty("documentation") final String documentation) {
        this.name = name;
        this.attribute = Objects.requireNonNullElse(attribute, false);
        this.text = Objects.requireNonNullElse(text, false);
        this.holds = Objects.requireNonNullElse(holds, false);
        this.dateTime = Objects.requireNonNullElse(dateTime, false);
        this.documentation = documentation;
    }

    /// @return Its local name, without the `@` an attribute's step begins with.
    public String getName() {
        return name;
    }

    /// @return Whether it is an attribute.
    public boolean isAttribute() {
        return attribute;
    }

    /// @return Whether it may hold text, so that a path may end at it.
    public boolean isText() {
        return text;
    }

    /// @return Whether it may hold elements or attributes of its own, so that a path may go on through it.
    public boolean isHolds() {
        return holds;
    }

    /// @return Whether its text is a date and time.
    public boolean isDateTime() {
        return dateTime;
    }

    /// @return What the schema says about it, or null where it says nothing.
    public String getDocumentation() {
        return documentation;
    }

    /// @return Its step in a path: its name, after an `@` where it is an attribute.
    public String step() {
        return attribute
                ? "@" + name
                : name;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final TargetSchemaNode that = (TargetSchemaNode) o;
        return attribute == that.attribute
               && text == that.text
               && holds == that.holds
               && dateTime == that.dateTime
               && Objects.equals(name, that.name)
               && Objects.equals(documentation, that.documentation);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, attribute, text, holds, dateTime, documentation);
    }

    @Override
    public String toString() {
        return "TargetSchemaNode{name=" + name + ", attribute=" + attribute + ", text=" + text + ", holds=" + holds
               + ", dateTime=" + dateTime + '}';
    }
}
