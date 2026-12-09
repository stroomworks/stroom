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

/// Asks for a translation to be revised: the records of a stream a person marked as translated wrongly, and
/// a note to the AI. The records are named by number, never sent as text, so that only what the stream holds
/// can be put to the AI; the server reads them from the stream again.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ReviseRequest {

    /// The most records that may be marked at once. Each one goes to the AI with what the translation made of
    /// it, and every candidate is run over each of them.
    public static final int MOST_RECORDS = 20;

    @JsonProperty
    private final String bindingUuid;
    @JsonProperty
    private final Long streamId;
    @JsonProperty
    private final List<Integer> recordNumbers;
    @JsonProperty
    private final String note;

    /// @param bindingUuid   The translation the records were reviewed under, which must still be the learner's
    ///                      draft or translation in use.
    /// @param streamId      The stream the records are from.
    /// @param recordNumbers The records marked as translated wrongly, by number as the review showed them; may
    ///                      be empty where there is a note.
    /// @param note          What to tell the AI; may be empty where records are marked.
    @JsonCreator
    public ReviseRequest(@JsonProperty("bindingUuid") final String bindingUuid,
                         @JsonProperty("streamId") final Long streamId,
                         @JsonProperty("recordNumbers") final List<Integer> recordNumbers,
                         @JsonProperty("note") final String note) {
        this.bindingUuid = bindingUuid;
        this.streamId = streamId;
        this.recordNumbers = recordNumbers == null
                ? List.of()
                : List.copyOf(recordNumbers);
        this.note = note;
    }

    /// @return The translation the records were reviewed under.
    public String getBindingUuid() {
        return bindingUuid;
    }

    /// @return The stream the records are from.
    public Long getStreamId() {
        return streamId;
    }

    /// @return The records marked as translated wrongly, by number; may be empty.
    public List<Integer> getRecordNumbers() {
        return recordNumbers;
    }

    /// @return What to tell the AI; may be null or empty.
    public String getNote() {
        return note;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final ReviseRequest that = (ReviseRequest) o;
        return Objects.equals(bindingUuid, that.bindingUuid)
               && Objects.equals(streamId, that.streamId)
               && Objects.equals(recordNumbers, that.recordNumbers)
               && Objects.equals(note, that.note);
    }

    @Override
    public int hashCode() {
        return Objects.hash(bindingUuid, streamId, recordNumbers, note);
    }
}
