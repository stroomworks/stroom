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
import stroom.util.shared.BaseCriteria;
import stroom.util.shared.CriteriaFieldSort;
import stroom.util.shared.PageRequest;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/**
 * The changes a trace tried to make to one learnt pathway that a lock refused, newest first unless the
 * grid asks otherwise.
 */
@JsonInclude(Include.NON_NULL)
public class FindPathwayViolationCriteria extends BaseCriteria {

    @JsonProperty
    private final DocRef pathwaysDocRef;
    @JsonProperty
    private final String pathwayName;
    /** Which span of time to list, or null for all of it. */
    @JsonProperty
    private final TimeRange timeRange;
    /** The uuid of the node to list violations of, or null for every node. */
    @JsonProperty
    private final String node;
    /** The highest violation number to list, or null for no limit. */
    @JsonProperty
    private final Long upTo;

    @JsonCreator
    public FindPathwayViolationCriteria(@JsonProperty("pageRequest") final PageRequest pageRequest,
                                        @JsonProperty("sortList") final List<CriteriaFieldSort> sortList,
                                        @JsonProperty("pathwaysDocRef") final DocRef pathwaysDocRef,
                                        @JsonProperty("pathwayName") final String pathwayName,
                                        @JsonProperty("timeRange") final TimeRange timeRange,
                                        @JsonProperty("node") final String node,
                                        @JsonProperty("upTo") final Long upTo) {
        super(pageRequest, sortList);
        this.pathwaysDocRef = pathwaysDocRef;
        this.pathwayName = pathwayName;
        this.timeRange = timeRange;
        this.node = node;
        this.upTo = upTo;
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

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass() || !super.equals(o)) {
            return false;
        }
        final FindPathwayViolationCriteria that = (FindPathwayViolationCriteria) o;
        return Objects.equals(pathwaysDocRef, that.pathwaysDocRef)
               && Objects.equals(pathwayName, that.pathwayName)
               && Objects.equals(timeRange, that.timeRange)
               && Objects.equals(node, that.node)
               && Objects.equals(upTo, that.upTo);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), pathwaysDocRef, pathwayName, timeRange, node, upTo);
    }

    @Override
    public String toString() {
        return "FindPathwayViolationCriteria{pathwaysDocRef=" + pathwaysDocRef
               + ", pathwayName='" + pathwayName + "', timeRange=" + timeRange + ", node='" + node
               + "', upTo=" + upTo + "}";
    }
}
