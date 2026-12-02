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

/// What the model writes for a transform: an XSLT stylesheet, or a mapping that Stroom checks and compiles
/// into one. Either way the transform runs a stylesheet; a mapping makes every decision the translation
/// takes a table with a stated fallback, which a person can read and a check can test.
public enum TransformLanguage implements HasDisplayValue {
    XSLT("XSLT"),
    MAPPING("Mapping");

    private final String displayValue;

    TransformLanguage(final String displayValue) {
        this.displayValue = displayValue;
    }

    @Override
    public String getDisplayValue() {
        return displayValue;
    }
}
