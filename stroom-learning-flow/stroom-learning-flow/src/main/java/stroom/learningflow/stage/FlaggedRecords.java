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

import stroom.learningflow.learning.FlaggedRecord;

import java.util.List;

/// Storage for the records a person marked as translated wrongly when they asked for a translation to be
/// revised. A revision is a session like any other, resumed by the worker on whichever node picks it up, and
/// every candidate it is asked for is held to these records; so they are kept against the session rather
/// than only in the request that opened it.
///
/// What was marked is kept with the record, not just where it sat in the stream, because the translation
/// that wrote it may be replaced while the session waits, and the gate needs what was marked as wrong to
/// tell a changed output from an unchanged one.
///
/// Tests keep them in memory; a node uses the `learning_flow_flagged_record` table.
public interface FlaggedRecords {

    /// Keeps the records a session was opened to revise.
    ///
    /// @param attemptId The session.
    /// @param records   The records, in the order the person's review listed them.
    void flag(long attemptId, List<FlaggedRecord> records);

    /// Gets the records a session was opened to revise.
    ///
    /// @param attemptId The session.
    /// @return The records in the order they were kept; empty if the session revises none.
    List<FlaggedRecord> of(long attemptId);
}
