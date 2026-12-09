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

/// What one check said about a translation when it was judged: whether it was met, and what it found, e.g.
/// the literals written into a stylesheet, or how many records a translation declared it skipped. The
/// findings are kept with the session that learned the translation, apart from its scores, because they
/// quote the stream; they are shown only to someone who may view data. They can also be worked out again,
/// by today's checks, over the stream it learned from.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CheckFinding {

    @JsonProperty
    private final Check check;
    @JsonProperty
    private final CheckState state;
    @JsonProperty
    private final boolean met;
    @JsonProperty
    private final List<String> findings;
    @JsonProperty
    private final int more;

    /// @param check    The check.
    /// @param state    Whether it is a gate or advice.
    /// @param met      Whether the translation met the check's threshold.
    /// @param findings What the check said, each once, up to a limit.
    /// @param more     How many more different things it said beyond the limit.
    @JsonCreator
    public CheckFinding(@JsonProperty("check") final Check check,
                        @JsonProperty("state") final CheckState state,
                        @JsonProperty("met") final Boolean met,
                        @JsonProperty("findings") final List<String> findings,
                        @JsonProperty("more") final Integer more) {
        this.check = check;
        this.state = state;
        this.met = Objects.requireNonNullElse(met, false);
        this.findings = findings == null
                ? List.of()
                : List.copyOf(findings);
        this.more = Objects.requireNonNullElse(more, 0);
    }

    /// @return The check.
    public Check getCheck() {
        return check;
    }

    /// @return Whether it is a gate or advice.
    public CheckState getState() {
        return state;
    }

    /// @return Whether the translation met the check's threshold.
    public boolean isMet() {
        return met;
    }

    /// @return What the check said, each once, up to a limit; empty where it said nothing.
    public List<String> getFindings() {
        return findings;
    }

    /// @return How many more different things it said beyond those listed.
    public int getMore() {
        return more;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final CheckFinding that = (CheckFinding) o;
        return met == that.met
               && more == that.more
               && check == that.check
               && state == that.state
               && Objects.equals(findings, that.findings);
    }

    @Override
    public int hashCode() {
        return Objects.hash(check, state, met, findings, more);
    }

    @Override
    public String toString() {
        return "CheckFinding{" + check + ", " + state + ", met=" + met + ", " + findings + ", more=" + more + '}';
    }
}
