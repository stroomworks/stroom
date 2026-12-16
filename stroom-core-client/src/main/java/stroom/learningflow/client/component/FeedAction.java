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

/// An action a person can take on a Smart Pipeline from the Learning Status tab. An action applies to one of
/// three things: the current learning run (approve, reject, give more, finish with Unknowns, answer), the
/// learner (learn again, stop learning) or the translation in use (improve, remove). Go to Setup opens the
/// document instead. Each action holds its button's label, and whether pressing it opens a dialog.
public enum FeedAction {
    /// Approves the translation a run drafted, when the document requires new translations to be approved.
    APPROVE("Approve", false),
    /// Discards the translation a run drafted and learns the feed again, keeping any notes for the AI as
    /// guidance; asks for the notes.
    SEND_BACK("Send back with notes", true),
    /// Rejects the translation a run drafted; asks why.
    REJECT("Reject", true),
    /// Gives a paused run more tokens or minutes. The extra applies to that run only, not to the document.
    GRANT("Give it more", true),
    /// Sends a paused run to the fallback step, which learns to mark the records still not translated as
    /// Unknown events. A run that runs out of budget pauses for a person rather than doing this itself.
    EXHAUST("Finish with Unknowns", false),
    /// Answers the question the run stopped at, in place of the AI.
    ANSWER("Answer it myself", false),
    /// Asks for the translation in use to be improved.
    IMPROVE("Improve", true),
    /// Learns a new translation from scratch, starting from the next stream. Not offered while a draft waits
    /// for review, which [#SEND_BACK] sends back instead.
    RELEARN("Learn again", false),
    /// Stops learning: the learner gives up, and streams nothing can translate fail with the reason given;
    /// asks why.
    GIVE_UP("Stop learning", true),
    /// Removes the translation in use; asks why.
    RETRACT("Remove translation", true),
    /// Opens the Learning Flow's Setup tab at the AI model and instructions section, where learning is
    /// switched on.
    OPEN_SETTINGS("Go to Setup", false);

    private final String label;
    private final boolean opensDialog;

    FeedAction(final String label, final boolean opensDialog) {
        this.label = label;
        this.opensDialog = opensDialog;
    }

    /// @return The label on the action's button.
    public String getLabel() {
        return label;
    }

    /// @return Whether pressing the action's button opens a dialog, which its button says to assistive
    ///         technology, since its label no longer ends in an ellipsis.
    public boolean isOpensDialog() {
        return opensDialog;
    }
}
