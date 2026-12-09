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
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// How a translation did on one check, kept with the session that learned it so that a person can see why it
/// passed or why it stopped: the gates it cleared or fell short of and the advice it was given. Only numbers
/// are kept, never what the check said about a record, because that can quote the stream's own text. For a
/// check that judges records one at a time, that includes where in the translation's output the events that
/// fell short were, so that a person can find them.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CheckResult {

    /// The most positions of events that fell short kept for one check. The rest are counted, not listed.
    public static final int MOST_LISTED = 20;

    @JsonProperty
    private final Check check;
    @JsonProperty
    private final CheckState state;
    @JsonProperty
    private final double score;
    @JsonProperty
    private final double threshold;
    @JsonProperty
    private final List<Integer> failingRecords;
    @JsonProperty
    private final Integer failing;
    @JsonProperty
    private final Integer said;

    /// Creates a result with no events listed as falling short.
    ///
    /// @param check     The check.
    /// @param state     Whether it was advice or a gate.
    /// @param score     What the translation scored on it: the least of the steps it judged.
    /// @param threshold The score it had to reach.
    public CheckResult(final Check check, final CheckState state, final Double score, final Double threshold) {
        this(check, state, score, threshold, null, null);
    }

    /// Creates a result that says nothing beyond its score.
    ///
    /// @param check          The check.
    /// @param state          Whether it was advice or a gate.
    /// @param score          What the translation scored on it: the least of the steps it judged.
    /// @param threshold      The score it had to reach.
    /// @param failingRecords Where in the translation's output the events that fell short were, counting
    ///                       from 1, in order; at most [#MOST_LISTED] of them. Null or empty for none.
    /// @param failing        How many events fell short in all, which may be more than are listed; null
    ///                       for as many as are listed. Ignored where none are listed.
    public CheckResult(final Check check,
                       final CheckState state,
                       final Double score,
                       final Double threshold,
                       final List<Integer> failingRecords,
                       final Integer failing) {
        this(check, state, score, threshold, failingRecords, failing, null);
    }

    /// Creates a result. A result stored before the events that fell short were kept has neither, and reads
    /// as none; one stored before what a check said was counted reads as having said nothing.
    ///
    /// @param check          The check.
    /// @param state          Whether it was advice or a gate.
    /// @param score          What the translation scored on it: the least of the steps it judged.
    /// @param threshold      The score it had to reach.
    /// @param failingRecords Where in the translation's output the events that fell short were, counting
    ///                       from 1, in order; at most [#MOST_LISTED] of them. Null or empty for none.
    /// @param failing        How many events fell short in all, which may be more than are listed; null
    ///                       for as many as are listed. Ignored where none are listed.
    /// @param said           How many different things the check said about the translation, across the
    ///                       steps it judged; null or zero for nothing. Only the count is kept here; what
    ///                       it said is kept apart, because it can quote the stream.
    @JsonCreator
    public CheckResult(@JsonProperty("check") final Check check,
                       @JsonProperty("state") final CheckState state,
                       @JsonProperty("score") final Double score,
                       @JsonProperty("threshold") final Double threshold,
                       @JsonProperty("failingRecords") final List<Integer> failingRecords,
                       @JsonProperty("failing") final Integer failing,
                       @JsonProperty("said") final Integer said) {
        this.check = check;
        this.state = state;
        this.score = Objects.requireNonNullElse(score, 0.0);
        this.threshold = Objects.requireNonNullElse(threshold, 0.0);
        // Kept as null rather than empty, so that a result with none is written as it was before they were
        // kept
        this.failingRecords = failingRecords == null || failingRecords.isEmpty()
                ? null
                : new ArrayList<>(failingRecords);
        final int listed = this.failingRecords == null
                ? 0
                : this.failingRecords.size();
        // A count only means something beside the events it counts; with none listed, none fell short
        if (listed == 0) {
            this.failing = null;
        } else {
            this.failing = failing == null || failing < listed
                    ? listed
                    : failing;
        }
        // Kept as null rather than zero, so that a result that said nothing is written as it was before
        // this was counted
        this.said = said == null || said <= 0
                ? null
                : said;
    }

    /// @return The check.
    public Check getCheck() {
        return check;
    }

    /// @return Whether it was advice or a gate.
    public CheckState getState() {
        return state;
    }

    /// @return What the translation scored on it.
    public double getScore() {
        return score;
    }

    /// @return The score it had to reach.
    public double getThreshold() {
        return threshold;
    }

    /// @return Where in the translation's output the events that fell short of this check were, counting
    ///         from 1, in order; at most [#MOST_LISTED] of them, and empty for none or where the check
    ///         measures the output as a whole.
    @JsonIgnore
    public List<Integer> getFailingRecords() {
        return failingRecords == null
                ? List.of()
                : failingRecords;
    }

    /// @return How many events fell short of this check in all, which may be more than
    ///         [#getFailingRecords] lists; zero for none.
    @JsonIgnore
    public int getFailing() {
        return failing == null
                ? 0
                : failing;
    }

    /// @return How many different things the check said about the translation, such as the records it
    ///         found declared skipped; zero for nothing. What it said is read with
    ///         `SupervisorResource.fetchFindings`, by someone who may view data.
    @JsonIgnore
    public int getSaid() {
        return said == null
                ? 0
                : said;
    }

    /// @return Whether the check said anything about the translation.
    @JsonIgnore
    public boolean hasSaid() {
        return getSaid() > 0;
    }

    /// @return Whether the score reached the threshold.
    @JsonIgnore
    public boolean isMet() {
        return score >= threshold;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final CheckResult that = (CheckResult) o;
        return Double.compare(score, that.score) == 0
               && Double.compare(threshold, that.threshold) == 0
               && check == that.check
               && state == that.state
               && Objects.equals(failingRecords, that.failingRecords)
               && Objects.equals(failing, that.failing)
               && Objects.equals(said, that.said);
    }

    @Override
    public int hashCode() {
        return Objects.hash(check, state, score, threshold, failingRecords, failing, said);
    }

    @Override
    public String toString() {
        return check + " " + state + " " + score + "/" + threshold + (failing == null
                ? ""
                : " failing " + failing + " " + failingRecords) + (said == null
                ? ""
                : " said " + said);
    }
}
