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

/// What the checks found when a draft translation was judged again over the stream it learned from, for a
/// person deciding whether to approve it; or why that can't be shown.
///
/// The findings quote the stream, so, like a session's prompts ([RebuiltPrompt]), they are worked out again
/// on request rather than stored: a stored copy would be readable without permission to view data, and would
/// outlive the stream under retention.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DraftFindings {

    @JsonProperty
    private final List<CheckFinding> checks;
    @JsonProperty
    private final String refusal;

    /// @param checks  What each check that ran found, in the order the checks are declared; empty where it
    ///                can't be shown.
    /// @param refusal Why it can't be shown, where it can't; null where it is.
    @JsonCreator
    public DraftFindings(@JsonProperty("checks") final List<CheckFinding> checks,
                         @JsonProperty("refusal") final String refusal) {
        this.checks = checks == null
                ? List.of()
                : List.copyOf(checks);
        this.refusal = refusal;
    }

    /// @param refusal Why the findings can't be shown.
    /// @return Findings refused, for that reason.
    public static DraftFindings refused(final String refusal) {
        return new DraftFindings(List.of(), refusal);
    }

    /// @return What each check that ran found; empty where it can't be shown.
    public List<CheckFinding> getChecks() {
        return checks;
    }

    /// @return Why it can't be shown; null where it is.
    public String getRefusal() {
        return refusal;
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
        return Objects.equals(checks, that.checks)
               && Objects.equals(refusal, that.refusal);
    }

    @Override
    public int hashCode() {
        return Objects.hash(checks, refusal);
    }

    @Override
    public String toString() {
        return refusal == null
                ? "DraftFindings{" + checks + '}'
                : "DraftFindings{refused: " + refusal + '}';
    }
}
