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

/// What the checks found about the translation a session learned, for a person deciding whether to approve
/// it; or why that can't be shown.
///
/// Usually these are what the checks said when the translation was judged as it was learned, kept with the
/// session. They can also be worked out again, by today's checks over the stream it learned from, and
/// [#isJudgedAgain] says which they are. Either way they quote the stream, so they are given only to
/// someone who may view data.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DraftFindings {

    @JsonProperty
    private final List<CheckFinding> checks;
    @JsonProperty
    private final String refusal;
    @JsonProperty
    private final boolean judgedAgain;

    /// @param checks      What each check that ran found, in the order the checks are declared; empty where
    ///                    it can't be shown.
    /// @param refusal     Why it can't be shown, where it can't; null where it is.
    /// @param judgedAgain Whether the translation was judged again just now, by today's checks, rather than
    ///                    these being what the checks said when it was learned; null is taken as false.
    @JsonCreator
    public DraftFindings(@JsonProperty("checks") final List<CheckFinding> checks,
                         @JsonProperty("refusal") final String refusal,
                         @JsonProperty("judgedAgain") final Boolean judgedAgain) {
        this.checks = checks == null
                ? List.of()
                : List.copyOf(checks);
        this.refusal = refusal;
        this.judgedAgain = Boolean.TRUE.equals(judgedAgain);
    }

    /// @param checks What each check that ran said when the translation was learned.
    /// @return The findings kept when it was learned.
    public static DraftFindings asLearned(final List<CheckFinding> checks) {
        return new DraftFindings(checks, null, false);
    }

    /// @param checks What each check that ran says when the translation is judged again just now.
    /// @return The findings worked out again.
    public static DraftFindings judgedAgain(final List<CheckFinding> checks) {
        return new DraftFindings(checks, null, true);
    }

    /// @param refusal Why the findings can't be shown.
    /// @return Findings refused, for that reason.
    public static DraftFindings refused(final String refusal) {
        return new DraftFindings(List.of(), refusal, false);
    }

    /// @return What each check that ran found; empty where it can't be shown.
    public List<CheckFinding> getChecks() {
        return checks;
    }

    /// @return Why it can't be shown; null where it is.
    public String getRefusal() {
        return refusal;
    }

    /// @return Whether the translation was judged again just now, by today's checks, rather than these
    ///         being what the checks said when it was learned.
    public boolean isJudgedAgain() {
        return judgedAgain;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final DraftFindings that = (DraftFindings) o;
        return judgedAgain == that.judgedAgain
               && Objects.equals(checks, that.checks)
               && Objects.equals(refusal, that.refusal);
    }

    @Override
    public int hashCode() {
        return Objects.hash(checks, refusal, judgedAgain);
    }

    @Override
    public String toString() {
        return refusal == null
                ? "DraftFindings{" + (judgedAgain
                ? "judged again: "
                : "as learned: ") + checks + '}'
                : "DraftFindings{refused: " + refusal + '}';
    }
}
