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

import stroom.util.shared.CriteriaFieldSort;
import stroom.util.shared.PageRequest;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/// Asks for what a translation learned from a stream, one row per mapping ([ReviewedMapping]), filtered and
/// sorted; and for a page of the records of one of them, each with what the translation made of it.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RecordReviewRequest {

    @JsonProperty
    private final String bindingUuid;
    @JsonProperty
    private final Long streamId;
    @JsonProperty
    private final String quickFilter;
    @JsonProperty
    private final List<CriteriaFieldSort> sortList;
    @JsonProperty
    private final String mappingKey;
    @JsonProperty
    private final PageRequest pageRequest;

    /// @param bindingUuid The translation to review; null for the learner's draft awaiting review, or its
    ///                    translation in use where it has no draft.
    /// @param streamId    The stream to review it over; null for the stream it learned from, or the first
    ///                    stream offered where that isn't known.
    /// @param quickFilter Which mappings to list, in the quick filter's terms over
    ///                    [ReviewedMapping#FIELD_DEFINITIONS]; null or blank for all of them.
    /// @param sortList    How to sort them, by the `FIELD_` names of [ReviewedMapping]; null or empty for the
    ///                    riskiest first.
    /// @param mappingKey  The mapping whose records to page through; null, or one no longer listed, for the
    ///                    first listed.
    /// @param pageRequest Which page of its records; null for the first.
    @JsonCreator
    public RecordReviewRequest(@JsonProperty("bindingUuid") final String bindingUuid,
                               @JsonProperty("streamId") final Long streamId,
                               @JsonProperty("quickFilter") final String quickFilter,
                               @JsonProperty("sortList") final List<CriteriaFieldSort> sortList,
                               @JsonProperty("mappingKey") final String mappingKey,
                               @JsonProperty("pageRequest") final PageRequest pageRequest) {
        this.bindingUuid = bindingUuid;
        this.streamId = streamId;
        this.quickFilter = quickFilter;
        this.sortList = sortList == null
                ? List.of()
                : List.copyOf(sortList);
        this.mappingKey = mappingKey;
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

    /// @return Which mappings to list; null or blank for all of them.
    public String getQuickFilter() {
        return quickFilter;
    }

    /// @return How to sort them; empty for the riskiest first.
    public List<CriteriaFieldSort> getSortList() {
        return sortList;
    }

    /// @return The mapping whose records to page through; null for the first listed.
    public String getMappingKey() {
        return mappingKey;
    }

    /// @return Which page of its records; null for the first.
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
               && Objects.equals(quickFilter, that.quickFilter)
               && Objects.equals(sortList, that.sortList)
               && Objects.equals(mappingKey, that.mappingKey)
               && Objects.equals(pageRequest, that.pageRequest);
    }

    @Override
    public int hashCode() {
        return Objects.hash(bindingUuid, streamId, quickFilter, sortList, mappingKey, pageRequest);
    }
}
