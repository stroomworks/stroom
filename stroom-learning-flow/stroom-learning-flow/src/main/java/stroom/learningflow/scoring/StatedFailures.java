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

package stroom.learningflow.scoring;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/// Recognises a record that says its action failed, from the record's own fields. Three things say so:
///
/// - a field that states a result (`res`, `result`, `status`, `outcome`, `success` and the like) whose value
///   is a failure word: `failed`, `denied`, `no`, `false`, `error` and the like, with any quotes around it
///   ignored, so that auditd's `res=failed'` counts;
/// - a field that holds an HTTP status (`status`, `sc-status`, `response` and the like) of 400 or more;
/// - any field whose text begins with a failure word, or says a failure in so many words, such as
///   `Failed password for root` or `pam_unix(sshd:auth): authentication failure`.
///
/// Each is a fixed rule, so that a record it names really does state a failure: a feed whose failures are
/// written some other way is not recognised, rather than a success being taken for a failure.
final class StatedFailures {

    /// The name of a field that states a result.
    private static final Pattern RESULT_FIELD = Pattern.compile(
            "(?i)^(res|result|status|outcome|success|succeeded|disposition|action_?result|auth_?result"
            + "|audit_?result|login_?result|logon_?result)$");
    /// A result field's value that says the action failed. Short words such as `no` count only here.
    private static final Pattern RESULT_FAILURE = Pattern.compile(
            "(?i)^(fail|failed|failure|denied|deny|rejected|reject|refused|error|invalid|unsuccessful|false|no"
            + "|blocked|forbidden|unauthori[sz]ed)\\b.*");
    /// The name of a field that holds an HTTP status.
    private static final Pattern STATUS_FIELD = Pattern.compile(
            "(?i)^(status|sc-?status|status_?code|http_?status|http_?status_?code|http_?code|response"
            + "|response_?code|response_?status)$");
    /// An HTTP status that says the request failed.
    private static final Pattern FAILED_STATUS = Pattern.compile("^[45]\\d\\d$");
    /// Any field's text that begins with a failure word.
    private static final Pattern BEGINS_FAILED = Pattern.compile(
            "(?i)^(failed|failure|denied|refused|rejected)\\b.*", Pattern.DOTALL);
    /// Any field's text that says a failure in so many words.
    private static final Pattern SAYS_FAILED = Pattern.compile(
            "(?i).*\\b(authentication failure|audit failure|logon failure|failed password|failed login"
            + "|login failed|logon failed|access denied|permission denied|invalid password)\\b.*",
            Pattern.DOTALL);
    /// The quotes a value may carry around it, as a parser that split on spaces leaves them.
    private static final String QUOTES = "\"'`";

    private StatedFailures() {
    }

    /// Says where a record states that its action failed.
    ///
    /// @param fields A record's fields by name, as [GapsScorer#named] gives them.
    /// @return The first field that says so, as the finding names it, e.g. `status is 403`; empty where the
    ///         record states no failure.
    static Optional<String> in(final Map<String, String> fields) {
        for (final Map.Entry<String, String> field : fields.entrySet()) {
            if (field.getValue() == null) {
                continue;
            }
            final String name = field.getKey();
            final String value = unquoted(field.getValue());
            if (fails(name, value)) {
                return Optional.of(name + " is " + shortened(value));
            }
        }
        return Optional.empty();
    }

    /// Whether a field's name says it states a result, e.g. `res` or `outcome`.
    ///
    /// @param name A field's name.
    /// @return Whether it does.
    static boolean isResult(final String name) {
        return name != null && RESULT_FIELD.matcher(name).matches();
    }

    private static boolean fails(final String name, final String value) {
        if (value.isEmpty()) {
            return false;
        }
        if (isResult(name) && RESULT_FAILURE.matcher(value).matches()) {
            return true;
        }
        if (STATUS_FIELD.matcher(name).matches() && FAILED_STATUS.matcher(value).matches()) {
            return true;
        }
        return BEGINS_FAILED.matcher(value).matches() || SAYS_FAILED.matcher(value).matches();
    }

    /// A value without the spaces and quotes around it.
    static String unquoted(final String value) {
        int start = 0;
        int end = value.length();
        while (start < end && (Character.isWhitespace(value.charAt(start))
                               || QUOTES.indexOf(value.charAt(start)) >= 0)) {
            start++;
        }
        while (end > start && (Character.isWhitespace(value.charAt(end - 1))
                               || QUOTES.indexOf(value.charAt(end - 1)) >= 0)) {
            end--;
        }
        return value.substring(start, end);
    }

    // A long message is named by its start, so that a finding stays short
    private static String shortened(final String value) {
        final String line = value.replaceAll("\\s+", " ");
        return line.length() <= 40
                ? "\"" + line + "\""
                : "\"" + line.substring(0, 40) + "…\"";
    }
}
