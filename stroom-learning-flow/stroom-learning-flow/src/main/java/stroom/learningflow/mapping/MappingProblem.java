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

package stroom.learningflow.mapping;

import java.util.Objects;

/// One thing wrong with a mapping, said so that the model can put it right in its next candidate.
///
/// @param pointer Where it is, as a JSON pointer into the mapping, e.g. `/tables/authAction/otherwise`, or
///                the empty string for the mapping as a whole.
/// @param message What is wrong, and what to write instead.
public record MappingProblem(String pointer, String message) {

    public MappingProblem {
        Objects.requireNonNull(pointer);
        Objects.requireNonNull(message);
    }

    /// @return The problem as one line, e.g. `/tables/authAction: the table has no "otherwise". …`.
    @Override
    public String toString() {
        return pointer.isEmpty()
                ? message
                : pointer + ": " + message;
    }

    /// Builds a JSON pointer from its parts, escaping each as RFC 6901 requires.
    ///
    /// @param parts The names and indexes along the way, e.g. `tables`, `authAction`.
    /// @return The pointer, e.g. `/tables/authAction`.
    public static String pointer(final String... parts) {
        final StringBuilder pointer = new StringBuilder();
        for (final String part : parts) {
            pointer.append('/').append(part.replace("~", "~0").replace("/", "~1"));
        }
        return pointer.toString();
    }
}
