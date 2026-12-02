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

package stroom.learningflow.stage;

import java.util.function.Supplier;

/// Gives each learning session the [DeferredWorker] carries on a [Stage] and a [StreamHeld] of its own.
///
/// Sessions run at once on different threads, and the components a stage uses are not safe to share between
/// them: the error receiver that the Data Splitter compiler and the schema scorer report through, the stream
/// held for the Stroom functions a stylesheet calls (a stream's year and time zone), and the fragment
/// runner's last output. On a node each session therefore runs in its own pipeline scope, as a child task of
/// the job that shows in the server tasks list and runs as the job's user.
@FunctionalInterface
public interface SessionScope {

    /// Wraps a session's work so that, when it is run, it has a stage and a stream holder of its own.
    ///
    /// This is called on the thread running the pass, so that what the wrapped work needs from that thread
    /// (its user and its task) can be captured; the work itself may then run on another thread.
    ///
    /// @param taskName What the session is called in the server tasks list.
    /// @param work     The session's work.
    /// @return The work, ready to run on any thread, returning what the work returned.
    Supplier<Boolean> scoped(String taskName, SessionWork work);

    /// One session's work, given its own stage and stream holder.
    @FunctionalInterface
    interface SessionWork {

        /// Does the work.
        ///
        /// @param stage      The session's own stage.
        /// @param streamHeld The session's own holder for the stream it learns from.
        /// @return Whether the session was advanced.
        boolean carry(Stage stage, StreamHeld streamHeld);
    }
}
