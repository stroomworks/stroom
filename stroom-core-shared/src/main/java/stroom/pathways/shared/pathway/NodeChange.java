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

package stroom.pathways.shared.pathway;

import stroom.pathways.shared.otel.trace.NanoTime;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * How many occasions have changed one node, and when it last changed, worked out from the stored
 * changes.
 *
 * <p>Occasions rather than changes: a trace, a narrowing run or one save of a user's edit counts
 * once, however many of the node's constraints it moved. The node's own tally is counted by the same
 * rule; this one can also be counted to a past moment.
 */
@JsonInclude(Include.NON_NULL)
public class NodeChange {

    @JsonProperty
    private final long count;
    @JsonProperty
    private final NanoTime lastUpdated;

    @JsonCreator
    public NodeChange(@JsonProperty("count") final Long count,
                      @JsonProperty("lastUpdated") final NanoTime lastUpdated) {
        this.count = Objects.requireNonNullElse(count, 0L);
        this.lastUpdated = lastUpdated;
    }

    /**
     * How many occasions have changed this node since it was learnt.
     */
    public long getCount() {
        return count;
    }

    public NanoTime getLastUpdated() {
        return lastUpdated;
    }
}
