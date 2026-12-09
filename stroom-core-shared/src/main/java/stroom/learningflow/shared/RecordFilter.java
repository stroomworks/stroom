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

import stroom.docref.HasDisplayValue;

/// Which of a stream's records a person reviewing a translation is shown.
public enum RecordFilter implements HasDisplayValue {
    /// Every record.
    ALL("All records"),
    /// The records the AI wasn't shown when it learned the translation. These are where a translation that
    /// fits its sample goes wrong, so they are worth reading first.
    NOT_SEEN_BY_AI("Not seen by the AI"),
    /// The records that didn't become an event: those the translation skipped, marked Unknown or made
    /// nothing of.
    NO_EVENT("Skipped, Unknown or nothing"),
    /// The records whose output fell short of at least one of the Learning Flow's checks.
    FELL_SHORT("Fell short of a check");

    private final String displayValue;

    RecordFilter(final String displayValue) {
        this.displayValue = displayValue;
    }

    @Override
    public String getDisplayValue() {
        return displayValue;
    }

    /// Whether a record is shown under this filter.
    ///
    /// A record whose seen-by-the-AI is not known (it isn't from the stream the translation learned from) is
    /// treated as not seen, since nothing says the AI saw it.
    ///
    /// @param record The record.
    /// @return Whether it is shown.
    public boolean admits(final ReviewedRecord record) {
        return switch (this) {
            case ALL -> true;
            case NOT_SEEN_BY_AI -> !Boolean.TRUE.equals(record.getSeenByAi());
            case NO_EVENT -> record.getOutcome() == null || !record.getOutcome().isTranslated();
            case FELL_SHORT -> !record.getShortfalls().isEmpty();
        };
    }
}
