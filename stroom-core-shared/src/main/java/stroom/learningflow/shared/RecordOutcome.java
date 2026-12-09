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

/// What a translation made of one record of a stream, as a person reviewing it reads it.
public enum RecordOutcome implements HasDisplayValue {
    /// One event.
    EVENT("Event"),
    /// More than one event.
    EVENTS("Events"),
    /// A declared skip: the translation says the record is deliberately not an event, e.g. a header line.
    SKIPPED("Skipped"),
    /// A marked Unknown event, written for a record the translation could not translate.
    UNKNOWN("Marked Unknown"),
    /// Nothing at all, not even a declared skip.
    NOTHING("Nothing");

    private final String displayValue;

    RecordOutcome(final String displayValue) {
        this.displayValue = displayValue;
    }

    @Override
    public String getDisplayValue() {
        return displayValue;
    }

    /// @return Whether the record became at least one event that isn't marked Unknown.
    public boolean isTranslated() {
        return this == EVENT || this == EVENTS;
    }
}
