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

package stroom.learningflow.client.component;

import stroom.docref.HasDisplayValue;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.SupervisorAttempt;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// A translation the Mapping tab ([MappingTab]) can show: a draft awaiting review, or the translation in use,
/// each named by the learning run that wrote it.
public final class MappingChoice implements HasDisplayValue {

    private final SupervisorAttempt run;
    private final boolean draft;

    private MappingChoice(final SupervisorAttempt run, final boolean draft) {
        this.run = Objects.requireNonNull(run);
        this.draft = draft;
    }

    /// The translations a learner's runs offer, drafts first: each draft awaiting review, then the translation
    /// the newest run that put one to use wrote. A run whose translation has gone (rejected, or replaced) or
    /// that learned from no stream offers nothing, since there is nothing to run over it.
    ///
    /// @param runs The learner's runs, newest first.
    /// @return What can be shown, in the order offered.
    public static List<MappingChoice> of(final List<SupervisorAttempt> runs) {
        final List<MappingChoice> choices = new ArrayList<>();
        for (final SupervisorAttempt run : runs) {
            if (run.getStatus() == AttemptStatus.AWAITING_REVIEW && showable(run)) {
                choices.add(new MappingChoice(run, true));
            }
        }
        runs.stream()
                .filter(run -> run.getStatus() == AttemptStatus.PROMOTED && showable(run))
                .findFirst()
                .ifPresent(run -> choices.add(new MappingChoice(run, false)));
        return choices;
    }

    private static boolean showable(final SupervisorAttempt run) {
        return run.getBindingUuid() != null && run.getInputId() != null;
    }

    /// @return The run that wrote the translation.
    public SupervisorAttempt getRun() {
        return run;
    }

    /// @return Whether the translation is a draft awaiting review, rather than the one in use.
    public boolean isDraft() {
        return draft;
    }

    /// @return How the chooser names it, e.g. "Draft from run 7, awaiting review".
    @Override
    public String getDisplayValue() {
        return draft
                ? "Draft from run " + run.getId() + ", awaiting review"
                : "In use, from run " + run.getId();
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingChoice that = (MappingChoice) o;
        return draft == that.draft && run.getId() == that.run.getId();
    }

    @Override
    public int hashCode() {
        return Objects.hash(run.getId(), draft);
    }

    @Override
    public String toString() {
        return getDisplayValue();
    }
}
