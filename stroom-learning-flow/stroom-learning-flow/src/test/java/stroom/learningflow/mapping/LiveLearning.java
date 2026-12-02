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

package stroom.learningflow.mapping;

import stroom.learningflow.mapping.ComparisonHarness.Arm;
import stroom.learningflow.mapping.ComparisonHarness.Feed;
import stroom.learningflow.mapping.ComparisonHarness.Judged;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/// One live conversation of the harnesses: a model is asked for a translation of a feed's records, and asked
/// again with what was wrong, up to [#CANDIDATES] times, as a learning session would.
final class LiveLearning {

    /// The most candidates one conversation is given.
    static final int CANDIDATES = 3;

    private static final String SYSTEM = "You write translations for Stroom, which turns security logs into "
                                         + "event-logging XML. Reply with exactly what is asked for, in one "
                                         + "fenced block, and nothing else.";

    private LiveLearning() {
    }

    /// Holds one conversation.
    ///
    /// @param model    The model.
    /// @param arm      Whether a stylesheet or a mapping is asked for.
    /// @param feed     The records to learn from.
    /// @param question The first question.
    /// @return What came of it.
    static Learned learn(final ChatModel model, final Arm arm, final Feed feed, final String question) {
        final List<ChatMessage> messages = new ArrayList<>();
        messages.add(SystemMessage.from(SYSTEM));
        messages.add(UserMessage.from(question));
        final StringBuilder transcript = new StringBuilder();
        long tokens = 0;
        int invented = 0;
        Judged judged = null;
        int candidates = 0;
        String error = null;
        try {
            while (candidates < CANDIDATES) {
                candidates++;
                final ChatResponse response = model.chat(messages);
                tokens += response.tokenUsage() == null
                        ? 0
                        : response.tokenUsage().totalTokenCount();
                final String reply = response.aiMessage().text();
                judged = ComparisonHarness.judge(arm, feed, reply);
                invented += judged.invented().size();
                transcript.append("## Candidate ").append(candidates).append("\n\n").append(reply).append("\n\n");
                if (judged.valid()) {
                    break;
                }
                transcript.append("### Feedback\n\n- ").append(String.join("\n- ", judged.feedback())).append("\n\n");
                messages.add(AiMessage.from(reply));
                messages.add(UserMessage.from("That candidate failed:\n- " + String.join("\n- ", judged.feedback())
                                              + "\n\nWrite it again, putting all of these right."));
            }
        } catch (final RuntimeException e) {
            error = e.getMessage();
            transcript.append("## Error\n\n").append(error).append("\n");
        }
        return new Learned(judged, candidates, tokens, invented, transcript, error);
    }


    // --------------------------------------------------------------------------------


    /// What came of one conversation.
    ///
    /// @param judged     The last candidate, as it was judged; null where the provider gave none.
    /// @param candidates How many candidates were asked for.
    /// @param tokens     The tokens the conversation used.
    /// @param invented   How many problems came from constructs the language does not have.
    /// @param transcript The replies and the feedback, as Markdown, for the caller to add to.
    /// @param error      The provider's error, where the conversation ended on one; null otherwise.
    record Learned(Judged judged,
                   int candidates,
                   long tokens,
                   int invented,
                   StringBuilder transcript,
                   String error) {

        /// @return Whether the last candidate passed every check.
        boolean valid() {
            return judged != null && judged.valid();
        }

        /// @return The valid candidate's stylesheet, where there is one.
        Optional<String> stylesheet() {
            return valid()
                    ? Optional.of(judged.stylesheet())
                    : Optional.empty();
        }
    }
}
