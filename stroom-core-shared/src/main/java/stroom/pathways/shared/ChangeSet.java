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

import stroom.pathways.shared.otel.trace.NanoTime;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * One entry of the Changes list: either a change set, which is the unbroken run of numbered changes
 * one trace or one run of the narrowing wrote, or a day, which is how one day the change history does
 * not reach differed from the day before.
 */
@JsonInclude(Include.NON_NULL)
public class ChangeSet {

    public enum Kind {
        CHANGES,
        DAY
    }

    @JsonProperty
    private final Kind kind;
    /** The first change number of a change set, which is also its id, or null for a day. */
    @JsonProperty
    private final Long firstSequence;
    /** The last change number of a change set, or null for a day. */
    @JsonProperty
    private final Long lastSequence;
    /** The day, counted in days since the epoch, or null for a change set. */
    @JsonProperty
    private final Integer day;
    /** When the change set was applied, or the start of the day. */
    @JsonProperty
    private final NanoTime time;
    @JsonProperty
    private final NanoTime traceTime;
    @JsonProperty
    private final String traceId;
    /** Where the trace behind the change set came from, or -1 where there is none. */
    @JsonProperty
    private final int source;
    /** How many rows are listed under this entry once the node filter has been applied. */
    @JsonProperty
    private final int count;
    /** Where this entry's own row sits in the whole list, given which entries are open. */
    @JsonProperty
    private final long row;
    /** Whether this change set brought the pathway into being. */
    @JsonProperty
    private final boolean creating;

    @JsonCreator
    public ChangeSet(@JsonProperty("kind") final Kind kind,
                     @JsonProperty("firstSequence") final Long firstSequence,
                     @JsonProperty("lastSequence") final Long lastSequence,
                     @JsonProperty("day") final Integer day,
                     @JsonProperty("time") final NanoTime time,
                     @JsonProperty("traceTime") final NanoTime traceTime,
                     @JsonProperty("traceId") final String traceId,
                     @JsonProperty("source") final Integer source,
                     @JsonProperty("count") final Integer count,
                     @JsonProperty("row") final Long row,
                     @JsonProperty("creating") final Boolean creating) {
        this.kind = kind;
        this.firstSequence = firstSequence;
        this.lastSequence = lastSequence;
        this.day = day;
        this.time = time;
        this.traceTime = traceTime;
        this.traceId = traceId;
        this.source = Objects.requireNonNullElse(source, -1);
        this.count = Objects.requireNonNullElse(count, 0);
        this.row = Objects.requireNonNullElse(row, 0L);
        this.creating = Objects.requireNonNullElse(creating, false);
    }

    public Kind getKind() {
        return kind;
    }

    public Long getFirstSequence() {
        return firstSequence;
    }

    public Long getLastSequence() {
        return lastSequence;
    }

    public Integer getDay() {
        return day;
    }

    public NanoTime getTime() {
        return time;
    }

    public NanoTime getTraceTime() {
        return traceTime;
    }

    public String getTraceId() {
        return traceId;
    }

    public int getSource() {
        return source;
    }

    public int getCount() {
        return count;
    }

    public long getRow() {
        return row;
    }

    public boolean isCreating() {
        return creating;
    }

    @Override
    public String toString() {
        return "ChangeSet{kind=" + kind + ", firstSequence=" + firstSequence + ", lastSequence=" + lastSequence
               + ", day=" + day
               + ", count=" + count + ", row=" + row + ", creating=" + creating + "}";
    }
}
