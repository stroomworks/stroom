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

import stroom.util.shared.PageRequest;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/// Asks for a page of a stream's records, each with what a translation made of it.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RecordReviewRequest {

    @JsonProperty
    private final String bindingUuid;
    @JsonProperty
    private final Long streamId;
    @JsonProperty
    private final RecordFilter filter;
    @JsonProperty
    private final PageRequest pageRequest;

    /// @param bindingUuid The translation to review; null for the learner's draft awaiting review, or its
    ///                    translation in use where it has no draft.
    /// @param streamId    The stream to review it over; null for the stream it learned from, or the first
    ///                    stream offered where that isn't known.
    /// @param filter      Which records; null for all of them.
    /// @param pageRequest Which page of them; null for the first.
    @JsonCreator
    public RecordReviewRequest(@JsonProperty("bindingUuid") final String bindingUuid,
                               @JsonProperty("streamId") final Long streamId,
                               @JsonProperty("filter") final RecordFilter filter,
                               @JsonProperty("pageRequest") final PageRequest pageRequest) {
        this.bindingUuid = bindingUuid;
        this.streamId = streamId;
        this.filter = Objects.requireNonNullElse(filter, RecordFilter.ALL);
        this.pageRequest = pageRequest;
    }

    /// @return The translation to review; null for the learner's default.
    public String getBindingUuid() {
        return bindingUuid;
    }

    /// @return The stream to review it over; null for the default.
    public Long getStreamId() {
        return streamId;
    }

    /// @return Which records.
    public RecordFilter getFilter() {
        return filter;
    }

    /// @return Which page of them; null for the first.
    public PageRequest getPageRequest() {
        return pageRequest;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final RecordReviewRequest that = (RecordReviewRequest) o;
        return Objects.equals(bindingUuid, that.bindingUuid)
               && Objects.equals(streamId, that.streamId)
               && filter == that.filter
               && Objects.equals(pageRequest, that.pageRequest);
    }

    @Override
    public int hashCode() {
        return Objects.hash(bindingUuid, streamId, filter, pageRequest);
    }
}
