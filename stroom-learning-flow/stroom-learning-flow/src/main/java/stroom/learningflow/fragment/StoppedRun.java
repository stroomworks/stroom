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

package stroom.learningflow.fragment;

import stroom.util.shared.StoredError;

import java.util.Objects;

/// Where and why a serving run stopped before the end of its stream: an element of the fragment logged a
/// fatal error, and the pipeline ended. A learned stylesheet stops this way on a record that matches two
/// template rules of the same priority, because it is run set to fail on one (see `TemplateTies`), and
/// any learned stylesheet or parser stops this way on any other fatal error.
///
/// A stopped run has passed downstream the records before the one it stopped on, and none after; the
/// processing task discards what the downstream wrote when the stream is deferred.
///
/// @param error  The fatal error that stopped the run.
/// @param index  The index (from 0) of the record, as the parser cut the stream, that the run stopped on;
///               -1 where the fragment has no parser of its own to count records.
/// @param record The record the run stopped on, as the parser cut it, as a document of its own; null
///               where the fragment has no parser of its own, or the error came before the first record.
public record StoppedRun(StoredError error, int index, String record) {

    public StoppedRun {
        Objects.requireNonNull(error, "error");
    }

    /// Describes the stop, for the reason a stream waits and for the session that relearns.
    ///
    /// @return The description.
    public String reason() {
        return "The translation stopped"
               + (index >= 0
                ? " on record " + (index + 1)
                : "")
               + " with a fatal error: " + error.getMessage();
    }
}
