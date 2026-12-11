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

import stroom.pathways.shared.pathway.HistoryRow;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One row of the Changes list: an entry's own row, or one change or difference listed under an open
 * entry. Every row carries its entry, so a page that starts part way through one still has it.
 */
@JsonInclude(Include.NON_NULL)
public class ChangeRow {

    @JsonProperty
    private final ChangeSet set;
    /** The change or difference this row shows, or null where the row is the entry's own. */
    @JsonProperty
    private final HistoryRow change;

    @JsonCreator
    public ChangeRow(@JsonProperty("set") final ChangeSet set,
                     @JsonProperty("change") final HistoryRow change) {
        this.set = set;
        this.change = change;
    }

    public ChangeSet getSet() {
        return set;
    }

    public HistoryRow getChange() {
        return change;
    }

    @Override
    public String toString() {
        return "ChangeRow{set=" + set + ", change=" + change + "}";
    }
}
