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

package stroom.pathways.shared;

import stroom.docref.DocRef;
import stroom.query.api.TimeRange;
import stroom.util.shared.PageRequest;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/**
 * Asks for one page of the rows of one pathway's Changes list, with the entries open as given.
 */
@JsonInclude(Include.NON_NULL)
public class FindChangeRowsRequest {

    @JsonProperty
    private final DocRef pathwaysDocRef;
    @JsonProperty
    private final String pathwayName;
    /** Which span of time to list, or null for all of it. */
    @JsonProperty
    private final TimeRange timeRange;
    /** The uuid of the node to list changes of, or null for every node. */
    @JsonProperty
    private final String node;
    /** The highest change number to list, or null for no limit. */
    @JsonProperty
    private final Long upTo;
    /** Whether every entry is open except those named in {@link #openSets} and {@link #openDays}. */
    @JsonProperty
    private final boolean openAll;
    /** The change sets whose open state differs from {@link #openAll}, by id. */
    @JsonProperty
    private final List<Long> openSets;
    /** The days whose open state differs from {@link #openAll}. */
    @JsonProperty
    private final List<Integer> openDays;
    /** Which rows to return, counted over the whole list as laid out. */
    @JsonProperty
    private final PageRequest pageRequest;

    @JsonCreator
    public FindChangeRowsRequest(@JsonProperty("pathwaysDocRef") final DocRef pathwaysDocRef,
                                 @JsonProperty("pathwayName") final String pathwayName,
                                 @JsonProperty("timeRange") final TimeRange timeRange,
                                 @JsonProperty("node") final String node,
                                 @JsonProperty("upTo") final Long upTo,
                                 @JsonProperty("openAll") final Boolean openAll,
                                 @JsonProperty("openSets") final List<Long> openSets,
                                 @JsonProperty("openDays") final List<Integer> openDays,
                                 @JsonProperty("pageRequest") final PageRequest pageRequest) {
        this.pathwaysDocRef = pathwaysDocRef;
        this.pathwayName = pathwayName;
        this.timeRange = timeRange;
        this.node = node;
        this.upTo = upTo;
        this.openAll = Objects.requireNonNullElse(openAll, false);
        this.openSets = openSets;
        this.openDays = openDays;
        this.pageRequest = pageRequest == null
                ? PageRequest.createDefault()
                : pageRequest;
    }

    public DocRef getPathwaysDocRef() {
        return pathwaysDocRef;
    }

    public String getPathwayName() {
        return pathwayName;
    }

    public TimeRange getTimeRange() {
        return timeRange;
    }

    public String getNode() {
        return node;
    }

    public Long getUpTo() {
        return upTo;
    }

    public boolean isOpenAll() {
        return openAll;
    }

    public List<Long> getOpenSets() {
        return openSets;
    }

    public List<Integer> getOpenDays() {
        return openDays;
    }

    public PageRequest getPageRequest() {
        return pageRequest;
    }

    @Override
    public String toString() {
        return "FindChangeRowsRequest{pathwaysDocRef=" + pathwaysDocRef + ", pathwayName='" + pathwayName
               + "', timeRange=" + timeRange + ", node='" + node + "', upTo=" + upTo
               + ", openAll=" + openAll + ", openSets=" + openSets + ", openDays=" + openDays
               + ", pageRequest=" + pageRequest + "}";
    }
}
