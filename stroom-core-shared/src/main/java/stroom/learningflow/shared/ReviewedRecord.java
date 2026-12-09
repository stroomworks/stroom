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

/// One record of a stream and what a translation made of it, for a person reviewing the translation. It
/// quotes the stream, so it is made on request and never stored.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ReviewedRecord {

    @JsonProperty
    private final int number;
    @JsonProperty
    private final String input;
    @JsonProperty
    private final boolean asReceived;
    @JsonProperty
    private final String output;
    @JsonProperty
    private final RecordOutcome outcome;
    @JsonProperty
    private final int events;
    @JsonProperty
    private final String skipReason;
    @JsonProperty
    private final String problem;
    @JsonProperty
    private final List<String> shortfalls;
    @JsonProperty
    private final Boolean seenByAi;

    /// @param number     Where the record sits in the stream, counting from 1, in the parser's order.
    /// @param input      The record: as it arrived where `asReceived`, otherwise as the parser wrote it.
    /// @param asReceived Whether `input` is the record's text as it arrived. It is not where the parser doesn't
    ///                   report where it split each record (the JSON and XML parsers).
    /// @param output     What the translation wrote for the record; null where it wrote nothing.
    /// @param outcome    What the record became.
    /// @param events     How many events it became, a marked Unknown included.
    /// @param skipReason Why the translation skipped it, where it declared a skip.
    /// @param problem    The first error the translation reported for the record, where it reported one.
    /// @param shortfalls The names of the checks its output fell short of; empty for none.
    /// @param seenByAi   Whether the AI was shown the record when it learned the translation; null where that
    ///                   isn't known, because the record isn't from the stream it learned from.
    @JsonCreator
    public ReviewedRecord(@JsonProperty("number") final Integer number,
                          @JsonProperty("input") final String input,
                          @JsonProperty("asReceived") final Boolean asReceived,
                          @JsonProperty("output") final String output,
                          @JsonProperty("outcome") final RecordOutcome outcome,
                          @JsonProperty("events") final Integer events,
                          @JsonProperty("skipReason") final String skipReason,
                          @JsonProperty("problem") final String problem,
                          @JsonProperty("shortfalls") final List<String> shortfalls,
                          @JsonProperty("seenByAi") final Boolean seenByAi) {
        this.number = Objects.requireNonNullElse(number, 0);
        this.input = input;
        this.asReceived = Objects.requireNonNullElse(asReceived, false);
        this.output = output;
        this.outcome = outcome;
        this.events = Objects.requireNonNullElse(events, 0);
        this.skipReason = skipReason;
        this.problem = problem;
        this.shortfalls = shortfalls == null
                ? List.of()
                : List.copyOf(shortfalls);
        this.seenByAi = seenByAi;
    }

    /// @return Where the record sits in the stream, counting from 1.
    public int getNumber() {
        return number;
    }

    /// @return The record, as it arrived where [#isAsReceived], otherwise as the parser wrote it.
    public String getInput() {
        return input;
    }

    /// @return Whether [#getInput] is the record's text as it arrived.
    public boolean isAsReceived() {
        return asReceived;
    }

    /// @return What the translation wrote for the record; null where it wrote nothing.
    public String getOutput() {
        return output;
    }

    /// @return What the record became.
    public RecordOutcome getOutcome() {
        return outcome;
    }

    /// @return How many events it became, a marked Unknown included.
    public int getEvents() {
        return events;
    }

    /// @return Why the translation skipped it, where it declared a skip; otherwise null.
    public String getSkipReason() {
        return skipReason;
    }

    /// @return The first error the translation reported for the record, where it reported one; otherwise
    ///         null.
    public String getProblem() {
        return problem;
    }

    /// @return The names of the checks its output fell short of; empty for none.
    public List<String> getShortfalls() {
        return shortfalls;
    }

    /// @return Whether the AI was shown the record when it learned the translation; null where that isn't
    ///         known.
    public Boolean getSeenByAi() {
        return seenByAi;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final ReviewedRecord that = (ReviewedRecord) o;
        return number == that.number
               && asReceived == that.asReceived
               && events == that.events
               && Objects.equals(input, that.input)
               && Objects.equals(output, that.output)
               && outcome == that.outcome
               && Objects.equals(skipReason, that.skipReason)
               && Objects.equals(problem, that.problem)
               && Objects.equals(shortfalls, that.shortfalls)
               && Objects.equals(seenByAi, that.seenByAi);
    }

    @Override
    public int hashCode() {
        return Objects.hash(number, input, asReceived, output, outcome, events, skipReason, problem, shortfalls,
                seenByAi);
    }

    @Override
    public String toString() {
        return "ReviewedRecord{" + number + ", " + outcome + ", events=" + events + ", shortfalls=" + shortfalls
               + ", seenByAi=" + seenByAi + '}';
    }
}
