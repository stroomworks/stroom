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

/// One kind of record of a learned mapping: the test that picks out its records, and either its own part of
/// the event or why its records are skipped. Kinds are tried in order and the first whose test passes wins.
/// Its key is [MappingKeys#kind].
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingKindView {

    @JsonProperty
    private final String name;
    @JsonProperty
    private final String when;
    @JsonProperty
    private final String skip;
    @JsonProperty
    private final List<MappingSlotView> event;

    /// @param name  The kind's name.
    /// @param when  The XPath test that picks out the kind's records.
    /// @param skip  Why the kind's records are skipped; null where they become events.
    /// @param event The kind's own part of the event, in order; empty where the kind is skipped.
    @JsonCreator
    public MappingKindView(@JsonProperty("name") final String name,
                           @JsonProperty("when") final String when,
                           @JsonProperty("skip") final String skip,
                           @JsonProperty("event") final List<MappingSlotView> event) {
        this.name = name;
        this.when = when;
        this.skip = skip;
        this.event = event == null
                ? List.of()
                : List.copyOf(event);
    }

    /// @return The kind's name.
    public String getName() {
        return name;
    }

    /// @return The XPath test that picks out the kind's records.
    public String getWhen() {
        return when;
    }

    /// @return Why the kind's records are skipped; null where they become events.
    public String getSkip() {
        return skip;
    }

    /// @return The kind's own part of the event; empty where the kind is skipped.
    public List<MappingSlotView> getEvent() {
        return event;
    }

    /// Not named as a getter, so that it is not written to JSON.
    ///
    /// @return Whether the kind's records are skipped rather than becoming events.
    public boolean skips() {
        return skip != null;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingKindView that = (MappingKindView) o;
        return Objects.equals(name, that.name)
               && Objects.equals(when, that.when)
               && Objects.equals(skip, that.skip)
               && Objects.equals(event, that.event);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, when, skip, event);
    }

    @Override
    public String toString() {
        return name + " when " + when + (skip == null
                ? " " + event
                : " skipped: " + skip);
    }
}
