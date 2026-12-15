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

import stroom.pathways.shared.pathway.HistoryBar;
import stroom.util.shared.PageResponse;
import stroom.util.shared.ResultPage;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/**
 * Entries of a Changes list around a centre entry. The page response says where the first of them
 * sits among every entry and how many entries there are.
 */
@JsonInclude(Include.NON_NULL)
public class ChangeSetPage extends ResultPage<ChangeSet> {

    /** The highest change number listed: the limit asked for, else the highest change read. */
    @JsonProperty
    private final long upTo;
    /** How many rows the whole list has, given which entries are open. */
    @JsonProperty
    private final long totalRows;
    /** The plot over the whole list, oldest bar first, counted over the filtered node. */
    @JsonProperty
    private final List<HistoryBar> bars;

    @JsonCreator
    public ChangeSetPage(@JsonProperty("values") final List<ChangeSet> values,
                         @JsonProperty("pageResponse") final PageResponse pageResponse,
                         @JsonProperty("upTo") final Long upTo,
                         @JsonProperty("totalRows") final Long totalRows,
                         @JsonProperty("bars") final List<HistoryBar> bars) {
        super(values, pageResponse);
        this.upTo = Objects.requireNonNullElse(upTo, 0L);
        this.totalRows = Objects.requireNonNullElse(totalRows, 0L);
        this.bars = bars;
    }

    public long getUpTo() {
        return upTo;
    }

    public long getTotalRows() {
        return totalRows;
    }

    public List<HistoryBar> getBars() {
        return bars;
    }
}
