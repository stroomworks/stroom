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

import stroom.util.shared.NullSafe;

import java.util.Objects;
import java.util.Optional;

/// A business rule as the rule dialog ([XPathAssertionEditorController]) builds it, so that nobody has to write
/// XPath: in each record (or only in those that have the `when` path), the `field` must have text, be empty,
/// equal a value or match a pattern. It is stored as the XPath it writes ([#xpath()]), and read back from that
/// XPath ([#parse(String)]) so that a rule built here opens here again; any other XPath is written by hand.
///
/// A class rather than a record: GWT warns that a record's accessor returning an enum is exposed to
/// JavaScript.
public final class BuiltRule {

    private static final String WHEN_START = "not(";
    private static final String WHEN_END = ") or ";
    private static final String HAS_TEXT = "[normalize-space(.) != '']";
    private static final String NOT = "not(";
    private static final String MATCHES = "[matches(., ";
    private static final String EQUALS = " = ";

    private final String when;
    private final String field;
    private final RuleTest test;
    private final String value;

    /// @param when  The path a record must have for the rule to apply to it, e.g. `EventDetail/Authenticate`;
    ///              blank for every record.
    /// @param field The path of the field the rule checks, e.g. `EventDetail/Authenticate/User/Id`.
    /// @param test  What the field must do.
    /// @param value The value or pattern it is compared with, where the test takes one; otherwise ignored.
    public BuiltRule(final String when, final String field, final RuleTest test, final String value) {
        this.when = when;
        this.field = field;
        this.test = test;
        this.value = value;
    }

    /// @return The path a record must have for the rule to apply to it; blank for every record.
    public String when() {
        return when;
    }

    /// @return The path of the field the rule checks.
    public String field() {
        return field;
    }

    /// @return What the field must do.
    public RuleTest test() {
        return test;
    }

    /// @return The value or pattern the field is compared with, where the test takes one.
    public String value() {
        return value;
    }

    /// @return The XPath that holds for a record that keeps the rule, as the business rules check evaluates
    ///         it: from the record, true or non-empty where the rule is kept.
    public String xpath() {
        final String body = switch (test) {
            case HAS_TEXT -> field + HAS_TEXT;
            case IS_EMPTY -> NOT + field + HAS_TEXT + ")";
            case EQUALS -> field + EQUALS + literal(value);
            case MATCHES -> field + MATCHES + literal(value) + ")]";
        };
        return NullSafe.isBlankString(when)
                ? body
                : WHEN_START + when.trim() + WHEN_END + body;
    }

    /// @return The rule in words, e.g. "EventDetail/Authenticate/User/Id must have text where there is
    ///         EventDetail/Authenticate", which names it where no name is given.
    public String describe() {
        final String must = field + " must " + test.getDisplayValue()
                            + (test.takesValue()
                ? " " + value
                : "");
        return NullSafe.isBlankString(when)
                ? must
                : must + " where there is " + when.trim();
    }

    /// Reads a rule back from the XPath [#xpath()] wrote for it. Paths must be plain paths from the record
    /// ([SchemaPaths#steps(String)]).
    ///
    /// @param xpath An assertion's XPath, or null.
    /// @return The rule; empty where the XPath isn't one this builds.
    public static Optional<BuiltRule> parse(final String xpath) {
        if (NullSafe.isBlankString(xpath)) {
            return Optional.empty();
        }
        String body = xpath.trim();
        String when = "";
        if (body.startsWith(WHEN_START) && body.contains(WHEN_END)) {
            final int end = body.indexOf(WHEN_END);
            final String candidate = body.substring(WHEN_START.length(), end);
            if (SchemaPaths.steps(candidate).isPresent()) {
                when = candidate;
                body = body.substring(end + WHEN_END.length());
            }
        }
        final String within = when;
        return body(body).map(rule -> new BuiltRule(within, rule.field(), rule.test(), rule.value()));
    }

    // Reads the part of the XPath that tests the field
    private static Optional<BuiltRule> body(final String body) {
        if (body.startsWith(NOT) && body.endsWith(HAS_TEXT + ")")) {
            return rule(body.substring(NOT.length(), body.length() - HAS_TEXT.length() - 1), RuleTest.IS_EMPTY,
                    "");
        }
        if (body.endsWith(HAS_TEXT)) {
            return rule(body.substring(0, body.length() - HAS_TEXT.length()), RuleTest.HAS_TEXT, "");
        }
        final int matches = body.indexOf(MATCHES);
        if (matches > 0 && body.endsWith(")]")) {
            return unquote(body.substring(matches + MATCHES.length(), body.length() - 2))
                    .flatMap(value -> rule(body.substring(0, matches), RuleTest.MATCHES, value));
        }
        final int equals = body.indexOf(EQUALS);
        if (equals > 0) {
            return unquote(body.substring(equals + EQUALS.length()))
                    .flatMap(value -> rule(body.substring(0, equals), RuleTest.EQUALS, value));
        }
        return Optional.empty();
    }

    private static Optional<BuiltRule> rule(final String field, final RuleTest test, final String value) {
        return SchemaPaths.steps(field).isPresent()
                ? Optional.of(new BuiltRule("", field, test, value))
                : Optional.empty();
    }

    // An XPath string literal: in single quotes, each single quote inside doubled
    private static String literal(final String value) {
        return "'" + Objects.requireNonNullElse(value, "").replace("'", "''") + "'";
    }

    // The value of a literal [#literal] wrote; empty where the text isn't one
    private static Optional<String> unquote(final String literal) {
        if (literal.length() < 2 || !literal.startsWith("'") || !literal.endsWith("'")) {
            return Optional.empty();
        }
        final String inside = literal.substring(1, literal.length() - 1);
        if (inside.replace("''", "").contains("'")) {
            return Optional.empty();
        }
        return Optional.of(inside.replace("''", "'"));
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof final BuiltRule that)) {
            return false;
        }
        return Objects.equals(when, that.when)
               && Objects.equals(field, that.field)
               && test == that.test
               && Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(when, field, test, value);
    }

    @Override
    public String toString() {
        return "BuiltRule{when=" + when + ", field=" + field + ", test=" + test + ", value=" + value + '}';
    }
}
