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

/// A stream a person may review a translation's records over, and why it is offered.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ReviewStream {

    @JsonProperty
    private final long streamId;
    @JsonProperty
    private final ReviewStreamRole role;

    /// @param streamId The stream's meta id.
    /// @param role     Why it is offered.
    @JsonCreator
    public ReviewStream(@JsonProperty("streamId") final Long streamId,
                        @JsonProperty("role") final ReviewStreamRole role) {
        this.streamId = Objects.requireNonNullElse(streamId, 0L);
        this.role = role;
    }

    /// @return The stream's meta id.
    public long getStreamId() {
        return streamId;
    }

    /// @return Why it is offered.
    public ReviewStreamRole getRole() {
        return role;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final ReviewStream that = (ReviewStream) o;
        return streamId == that.streamId && role == that.role;
    }

    @Override
    public int hashCode() {
        return Objects.hash(streamId, role);
    }

    @Override
    public String toString() {
        return "ReviewStream{" + streamId + ", " + role + '}';
    }
}
