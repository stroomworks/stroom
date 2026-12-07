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

/// What a record with values changed ([MappingTryRequest]) became when run through a learned mapping's
/// translation; or why it couldn't be run.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingTried {

    @JsonProperty
    private final MappingPreviewRecord record;
    @JsonProperty
    private final String refusal;

    /// @param record  The record, run as the preview's records were; null where it couldn't be.
    /// @param refusal Why it couldn't be run; null where it was.
    @JsonCreator
    public MappingTried(@JsonProperty("record") final MappingPreviewRecord record,
                        @JsonProperty("refusal") final String refusal) {
        this.record = record;
        this.refusal = refusal;
    }

    /// @param refusal Why the record couldn't be run.
    /// @return A reply saying so.
    public static MappingTried refused(final String refusal) {
        return new MappingTried(null, Objects.requireNonNull(refusal));
    }

    /// @return The record, run as the preview's records were; null where it couldn't be.
    public MappingPreviewRecord getRecord() {
        return record;
    }

    /// @return Why it couldn't be run; null where it was.
    public String getRefusal() {
        return refusal;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingTried that = (MappingTried) o;
        return Objects.equals(record, that.record) && Objects.equals(refusal, that.refusal);
    }

    @Override
    public int hashCode() {
        return Objects.hash(record, refusal);
    }

    @Override
    public String toString() {
        return refusal == null
                ? String.valueOf(record)
                : "refused: " + refusal;
    }
}
