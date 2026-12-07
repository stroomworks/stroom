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

import stroom.docref.DocRef;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.LearnerRef;
import stroom.learningflow.shared.PromotionMode;
import stroom.learningflow.shared.SupervisorAttempt;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingChoice {

    @Test
    void draftsAreOfferedFirstThenTheNewestTranslationInUse() {
        final List<MappingChoice> choices = MappingChoice.of(List.of(
                run(12, AttemptStatus.AWAITING_REVIEW, "b-12", 101L),
                run(11, AttemptStatus.PROMOTED, "b-11", 100L),
                run(10, AttemptStatus.AWAITING_REVIEW, "b-10", 99L),
                run(9, AttemptStatus.PROMOTED, "b-9", 98L)));

        assertThat(choices).extracting(MappingChoice::getDisplayValue).containsExactly(
                "Draft from run 12, awaiting review",
                "Draft from run 10, awaiting review",
                "In use, from run 11");
        assertThat(choices).extracting(MappingChoice::isDraft).containsExactly(true, true, false);
    }

    @Test
    void aRunWithNoTranslationOrNoStreamOffersNothing() {
        assertThat(MappingChoice.of(List.of(
                run(5, AttemptStatus.AWAITING_REVIEW, null, 101L),
                run(4, AttemptStatus.PROMOTED, "b-4", null),
                run(3, AttemptStatus.REJECTED, "b-3", 98L),
                run(2, AttemptStatus.ABANDONED, null, 97L)))).isEmpty();
        assertThat(MappingChoice.of(List.of())).isEmpty();
    }

    @Test
    void aChoiceIsTheSameChoiceWhenItsRunIsReadAgain() {
        assertThat(MappingChoice.of(List.of(run(7, AttemptStatus.AWAITING_REVIEW, "b-7", 1L))))
                .isEqualTo(MappingChoice.of(List.of(run(7, AttemptStatus.AWAITING_REVIEW, "b-7", 1L))));
    }

    private static SupervisorAttempt run(final long id,
                                         final AttemptStatus status,
                                         final String bindingUuid,
                                         final Long inputId) {
        return new SupervisorAttempt(id, new DocRef("LearningFlow", "doc-1"),
                new LearnerRef("p-1", "learningFlow"), "FIREWALL", "Raw Events", inputId, "node1a",
                PromotionMode.REVIEW, status, null, bindingUuid, 0.9, 0L, 0L, 0L, false, 0L, 0L, List.of(), false,
                null, List.of(), null, null);
    }
}
