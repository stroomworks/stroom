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

/// Where a learned mapping finds each record's time, for `EventTime/TimeCreated`, and how the time is
/// written. Its key is [MappingKeys#TIME].
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingTimeView {

    @JsonProperty
    private final String from;
    @JsonProperty
    private final String pattern;

    /// @param from    The XPath expression that selects the time, or joins its parts.
    /// @param pattern How the time is written, as settled from the sample; null where it isn't settled.
    @JsonCreator
    public MappingTimeView(@JsonProperty("from") final String from,
                           @JsonProperty("pattern") final String pattern) {
        this.from = from;
        this.pattern = pattern;
    }

    /// @return The XPath expression that selects the time.
    public String getFrom() {
        return from;
    }

    /// @return How the time is written; null where it isn't settled.
    public String getPattern() {
        return pattern;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingTimeView that = (MappingTimeView) o;
        return Objects.equals(from, that.from)
               && Objects.equals(pattern, that.pattern);
    }

    @Override
    public int hashCode() {
        return Objects.hash(from, pattern);
    }

    @Override
    public String toString() {
        return "time from " + from + (pattern == null
                ? ""
                : " as " + pattern);
    }
}
