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
import stroom.learningflow.shared.SupervisorAttempt;
import stroom.util.shared.NullSafe;

/// The words of the *Before you approve* section on the Learning Status tab, which links a draft translation
/// to everything a person needs to look at before approving it: stepping through it, the stream it learned
/// from and the documents it is made of. It is a plain class so that the wording can be tested without a
/// browser.
public final class DraftReview {

    /// The link that steps through the draft with the stream it learned from.
    public static final String STEP = "Step through it with the stream it learned from";
    /// Said in place of [#STEP] where the draft can't be stepped through on its own.
    public static final String NOT_STEPPABLE = "It can't be stepped through on its own: it reads XML or JSON, "
                                               + "and its pipeline is given a parser only while it runs.";

    /// What the line saying a run is awaiting review starts with, as the server words it
    /// (`Sessions.reason`), before its score and any reason it waits.
    static final String AWAITING_REVIEW = "Awaiting review, scored ";

    private DraftReview() {
        // Static utility
    }

    /// Why a run's draft waits for a person where its Learning Flow would otherwise have approved it, e.g.
    /// "learned from 3 records, fewer than the Learning Flow's minimum of 10, so a person approves it".
    ///
    /// @param run The run shown, or null.
    /// @return The reason, or null where it waits only because its Learning Flow is in review mode.
    public static String waitsBecause(final SupervisorAttempt run) {
        if (run == null || run.getStatus() != AttemptStatus.AWAITING_REVIEW || run.getDecision() == null
            || !run.getDecision().startsWith(AWAITING_REVIEW)) {
            return null;
        }
        // The score is a number, so the first colon after it starts the reason
        final String after = run.getDecision().substring(AWAITING_REVIEW.length());
        final int colon = after.indexOf(": ");
        return colon < 0 || after.substring(colon + 2).isBlank()
                ? null
                : after.substring(colon + 2).strip();
    }

    /// Whether a run has a draft waiting for someone to approve or reject it, which is when the section is
    /// shown.
    ///
    /// @param run The run shown, or null.
    /// @return Whether it is waiting for review with a draft to look at.
    public static boolean isWanted(final SupervisorAttempt run) {
        return run != null
               && run.getStatus() == AttemptStatus.AWAITING_REVIEW
               && run.getBindingUuid() != null;
    }

    /// The link that opens the stream a draft learned from, e.g. "Open the stream it learned from (1234)".
    ///
    /// @param streamId The stream's id, or null if the run learned from none.
    /// @return The link's text, or null if there is no stream to open.
    public static String stream(final Long streamId) {
        return streamId == null
                ? null
                : "Open the stream it learned from (" + streamId + ")";
    }

    /// The name of one of the documents a draft is made of, or what kind of document it is where it has none.
    ///
    /// @param document The document.
    /// @return Its name.
    public static String document(final DocRef document) {
        return NullSafe.isBlankString(document.getName())
                ? "Unnamed " + kind(document.getType())
                : document.getName();
    }

    /// The text of a link to one of the documents a draft is made of, saying what kind of document it opens,
    /// e.g. "Open the XSLT FIREWALL-2".
    ///
    /// @param document The document.
    /// @return The link's text.
    public static String openDocument(final DocRef document) {
        return "Open the " + kind(document.getType()) + " " + document(document);
    }

    /// What kind of document a type is, in words a person reading the Learning Status tab would use.
    ///
    /// @param type The document type, e.g. `TextConverter`.
    /// @return E.g. "text converter"; the type itself for a type with no plainer name.
    public static String kind(final String type) {
        if (type == null) {
            return "document";
        }
        return switch (type) {
            case "Pipeline" -> "pipeline";
            case "TextConverter" -> "text converter";
            case "XSLT" -> "XSLT";
            default -> type;
        };
    }
}
