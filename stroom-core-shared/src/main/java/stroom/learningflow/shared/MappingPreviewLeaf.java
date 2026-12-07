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

/// One value in the output a record became, and the part of the mapping that wrote it.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingPreviewLeaf {

    @JsonProperty
    private final String path;
    @JsonProperty
    private final String value;
    @JsonProperty
    private final String slot;

    /// @param path  The value's path below the event, e.g. `EventDetail/Authenticate/Action` or
    ///              `EventSource/Device/@Type`.
    /// @param value The value as written.
    /// @param slot  The key of the slot that wrote it, or `time`; null where none can be said to have.
    @JsonCreator
    public MappingPreviewLeaf(@JsonProperty("path") final String path,
                              @JsonProperty("value") final String value,
                              @JsonProperty("slot") final String slot) {
        this.path = path;
        this.value = value;
        this.slot = slot;
    }

    /// @return The value's path below the event, e.g. `EventDetail/Authenticate/Action` or
    ///         `EventSource/Device/@Type`.
    public String getPath() {
        return path;
    }

    /// @return The value as written.
    public String getValue() {
        return value;
    }

    /// @return The key of the slot that wrote it, or `time`; null where none can be said to have.
    public String getSlot() {
        return slot;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingPreviewLeaf that = (MappingPreviewLeaf) o;
        return Objects.equals(path, that.path)
               && Objects.equals(value, that.value)
               && Objects.equals(slot, that.slot);
    }

    @Override
    public int hashCode() {
        return Objects.hash(path, value, slot);
    }

    @Override
    public String toString() {
        return path + "=" + value + " ← " + slot;
    }
}
