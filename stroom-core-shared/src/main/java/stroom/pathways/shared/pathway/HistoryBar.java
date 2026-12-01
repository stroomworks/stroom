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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * One bar of the plot over the Changes table.
 *
 * <p>Bars are not all the same width. Where the change history reaches, a bar covers minutes or
 * hours and counts what taught the model in them. Where it does not, a bar covers a whole day and
 * counts what that day was given, worked out by comparing it with the day before. Only the server
 * knows where that boundary falls, so it sends the bars rather than a span to cut up.
 *
 * <p>The two sides do not count the same thing. A change bar counts distinct traces, one counting
 * once however much it taught. A day has no trace to count by, because its record keeps one trace
 * per bound whatever ran, so a day bar counts what moved between it and the day before instead -
 * the number of rows opening that day shows. The plot therefore scales each side against its own
 * tallest bar rather than against one shared number, and {@link #isWholeDay()} is what tells it
 * which side a bar is on.
 *
 * <p>A change bar carries a second count beside the first: {@link #getCount()} is the distinct
 * traces that taught the model in the bar, and {@link #getRefusedCount()} the distinct traces it
 * refused. The plot stacks the refused count red over the applied count blue, so one bar says both
 * what the model learnt in that slice and what it would not. A day bar refuses nothing - a refusal
 * is made against a model that already exists - so its refused count is always zero.
 */
@JsonInclude(Include.NON_NULL)
public class HistoryBar {

    @JsonProperty
    private final long fromMs;
    /** The last moment the bar covers, so a bar is from its start to this inclusive. */
    @JsonProperty
    private final long toMs;
    @JsonProperty
    private final long count;
    /**
     * Distinct traces refused in this bar, stacked red over the applied {@link #count}. Always zero
     * on a whole-day bar: a refusal is made against a model that already exists, so it has no place
     * in the days before the model came into being.
     */
    @JsonProperty
    private final long refusedCount;
    @JsonProperty
    private final boolean wholeDay;

    @JsonCreator
    public HistoryBar(@JsonProperty("fromMs") final Long fromMs,
                      @JsonProperty("toMs") final Long toMs,
                      @JsonProperty("count") final Long count,
                      @JsonProperty("refusedCount") final Long refusedCount,
                      @JsonProperty("wholeDay") final Boolean wholeDay) {
        this.fromMs = Objects.requireNonNullElse(fromMs, 0L);
        this.toMs = Objects.requireNonNullElse(toMs, 0L);
        this.count = Objects.requireNonNullElse(count, 0L);
        this.refusedCount = Objects.requireNonNullElse(refusedCount, 0L);
        this.wholeDay = Objects.requireNonNullElse(wholeDay, false);
    }

    /**
     * A bar that refuses nothing: the whole-day bars, and the equal-width buckets of the traces
     * list, neither of which stacks a refused count.
     */
    public HistoryBar(final Long fromMs,
                      final Long toMs,
                      final Long count,
                      final Boolean wholeDay) {
        this(fromMs, toMs, count, 0L, wholeDay);
    }

    public long getFromMs() {
        return fromMs;
    }

    public long getToMs() {
        return toMs;
    }

    public long getCount() {
        return count;
    }

    /**
     * Distinct traces refused in this bar, stacked red over the applied {@link #getCount()}. Always
     * zero on a whole-day bar.
     */
    public long getRefusedCount() {
        return refusedCount;
    }

    /**
     * Whether this bar covers a whole day the change history does not reach.
     *
     * <p>The plot hatches these and the scrubber steps across them a day at a time, because there is
     * no change within one to stop at.
     */
    public boolean isWholeDay() {
        return wholeDay;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final HistoryBar other = (HistoryBar) o;
        return fromMs == other.fromMs
               && toMs == other.toMs
               && count == other.count
               && refusedCount == other.refusedCount
               && wholeDay == other.wholeDay;
    }

    @Override
    public int hashCode() {
        return Objects.hash(fromMs, toMs, count, refusedCount, wholeDay);
    }

    @Override
    public String toString() {
        return "HistoryBar{fromMs=" + fromMs + ", toMs=" + toMs + ", count=" + count
               + ", refusedCount=" + refusedCount + ", wholeDay=" + wholeDay + "}";
    }
}
