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

/// Why a stream is offered to a person reviewing a translation.
public enum ReviewStreamRole implements HasDisplayValue {
    /// The stream the translation was learned from.
    LEARNED_FROM("learned from"),
    /// A stream waiting for the translation, which is a draft awaiting review.
    WAITING("waiting"),
    /// A stream the translation, which is in use, has translated.
    TRANSLATED("translated");

    private final String displayValue;

    ReviewStreamRole(final String displayValue) {
        this.displayValue = displayValue;
    }

    @Override
    public String getDisplayValue() {
        return displayValue;
    }
}
