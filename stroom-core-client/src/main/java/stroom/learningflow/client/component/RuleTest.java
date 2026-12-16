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

import stroom.docref.HasDisplayValue;

/// What a business rule built in the rule dialog ([XPathAssertionEditorController]) asks of its field, which
/// [BuiltRule] writes as XPath.
public enum RuleTest implements HasDisplayValue {
    /// The field is there and has text.
    HAS_TEXT("have text"),
    /// The field is missing, or has no text.
    IS_EMPTY("be empty"),
    /// The field's text is the value given.
    EQUALS("equal"),
    /// The field's text matches the regular expression given.
    MATCHES("match the pattern");

    private final String displayValue;

    RuleTest(final String displayValue) {
        this.displayValue = displayValue;
    }

    /// @return Whether the test compares the field with a value, which must then be given.
    public boolean takesValue() {
        return this == EQUALS || this == MATCHES;
    }

    @Override
    public String getDisplayValue() {
        return displayValue;
    }
}
