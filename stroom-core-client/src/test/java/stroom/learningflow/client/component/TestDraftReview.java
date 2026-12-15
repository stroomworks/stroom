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

class TestDraftReview {

    /// The section is shown only for a run that has a draft waiting for someone: not for one still learning,
    /// one already decided, or one waiting with no draft to look at.
    @Test
    void theSectionIsWantedOnlyForADraftAwaitingReview() {
        assertThat(DraftReview.isWanted(run(AttemptStatus.AWAITING_REVIEW, "b-1"))).isTrue();
        assertThat(DraftReview.isWanted(run(AttemptStatus.AWAITING_REVIEW, null))).isFalse();
        assertThat(DraftReview.isWanted(run(AttemptStatus.PROMOTED, "b-1"))).isFalse();
        assertThat(DraftReview.isWanted(run(AttemptStatus.IN_PROGRESS, null))).isFalse();
        assertThat(DraftReview.isWanted(null)).isFalse();
    }

    /// A draft says why it waits for a person where its Learning Flow would have approved it; one in review
    /// mode waits for that alone.
    @Test
    void aDraftSaysWhyItWaits() {
        assertThat(DraftReview.waitsBecause(decided(AttemptStatus.AWAITING_REVIEW,
                "Awaiting review, scored 0.97: learned from 3 records, fewer than the Learning Flow's minimum of "
                + "10, so a person approves it")))
                .isEqualTo("learned from 3 records, fewer than the Learning Flow's minimum of 10, so a person "
                           + "approves it");
        assertThat(DraftReview.waitsBecause(decided(AttemptStatus.AWAITING_REVIEW, "Awaiting review, scored 0.97")))
                .isNull();
        assertThat(DraftReview.waitsBecause(decided(AttemptStatus.PROMOTED,
                "Awaiting review, scored 0.97: learned from 3 records"))).describedAs("no longer waiting").isNull();
        assertThat(DraftReview.waitsBecause(decided(AttemptStatus.AWAITING_REVIEW, null))).isNull();
        assertThat(DraftReview.waitsBecause(null)).isNull();
    }

    @Test
    void theStreamIsNamedByItsId() {
        assertThat(DraftReview.stream(1234L)).isEqualTo("Open the stream it learned from (1234)");
        assertThat(DraftReview.stream(null)).isNull();
    }

    @Test
    void aDocumentIsLinkedByItsNameAndSaysWhatKindItIs() {
        final DocRef xslt = new DocRef("XSLT", "x-1", "FIREWALL learned-xsltFilter");
        final DocRef textConverter = new DocRef("TextConverter", "t-1", "FIREWALL learned-dsParser");
        final DocRef fragment = new DocRef("Pipeline", "p-1", "FIREWALL learned");

        assertThat(DraftReview.document(xslt)).isEqualTo("FIREWALL learned-xsltFilter");
        assertThat(DraftReview.openDocument(xslt)).isEqualTo("Open the XSLT FIREWALL learned-xsltFilter");
        assertThat(DraftReview.openDocument(textConverter))
                .isEqualTo("Open the text converter FIREWALL learned-dsParser");
        assertThat(DraftReview.openDocument(fragment)).isEqualTo("Open the pipeline FIREWALL learned");
    }

    @Test
    void aDocumentWithNoNameOrAnUnusualTypeIsStillLinked() {
        assertThat(DraftReview.document(new DocRef("TextConverter", "t-1", null)))
                .isEqualTo("Unnamed text converter");
        assertThat(DraftReview.document(new DocRef("XSLT", "x-1", " "))).isEqualTo("Unnamed XSLT");
        assertThat(DraftReview.kind("Dictionary")).isEqualTo("Dictionary");
        assertThat(DraftReview.kind(null)).isEqualTo("document");
    }

    private static SupervisorAttempt decided(final AttemptStatus status, final String decision) {
        return new SupervisorAttempt(7L, new DocRef("LearningFlow", "doc-1"),
                new LearnerRef("p-1", "learningFlow"), "FIREWALL", "Raw Events", 1L, "node1a",
                PromotionMode.AUTOMATIC, status, decision, "b-1", 0.97, 0L, 0L, 0L, false, 0L, 0L, List.of(), false,
                null, List.of(), null, null);
    }

    private static SupervisorAttempt run(final AttemptStatus status, final String bindingUuid) {
        return new SupervisorAttempt(7L, new DocRef("LearningFlow", "doc-1"),
                new LearnerRef("p-1", "learningFlow"), "FIREWALL", "Raw Events", 1L, "node1a",
                PromotionMode.REVIEW, status, null, bindingUuid, 0.9, 0L, 0L, 0L, false, 0L, 0L, List.of(), false,
                null, List.of(), null, null);
    }
}
