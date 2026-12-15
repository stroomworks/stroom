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

import stroom.learningflow.shared.TargetSchemaNode;
import stroom.util.shared.NullSafe;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/// The rules of the path picker ([SchemaPathPickerController]), kept apart from it so that they can be tested
/// without a browser: how a check's path is split into the steps a schema is walked by, what may be offered
/// at a step, and the words for what each element or attribute holds.
public final class SchemaPaths {

    private SchemaPaths() {
        // Static utility
    }

    /// Splits a path into its steps, where it is a plain path down from the record, e.g.
    /// `EventSource/User/Id` or `Data/@Name`, which is what the picker writes. A path with anything else in it
    /// (a predicate, a function, a step up, a leading `/`) is one the picker can't walk to.
    ///
    /// @param path A check's path, or null.
    /// @return Its steps; empty where it is blank or isn't a plain path.
    public static Optional<List<String>> steps(final String path) {
        if (NullSafe.isBlankString(path)) {
            return Optional.empty();
        }
        final List<String> steps = new ArrayList<>();
        for (final String step : path.trim().split("/", -1)) {
            if (!isStep(step)) {
                return Optional.empty();
            }
            steps.add(step);
        }
        for (int i = 0; i < steps.size() - 1; i++) {
            if (steps.get(i).startsWith("@")) {
                return Optional.empty();
            }
        }
        return Optional.of(List.copyOf(steps));
    }

    /// @param steps A path's steps.
    /// @return The path they make, e.g. `EventSource/User/Id`.
    public static String join(final List<String> steps) {
        return String.join("/", steps);
    }

    /// Says whether a path may end at an element or attribute: it holds text, and for a time, its text is a
    /// date and time; where the path may lead anywhere, any may end it.
    ///
    /// @param node An element or attribute the schema allows.
    /// @param kind What the path must lead to.
    /// @return Whether it may be chosen.
    public static boolean canEnd(final TargetSchemaNode node, final SchemaPathKind kind) {
        return switch (kind) {
            case DATE_TIME -> node.isDateTime();
            case ANY -> true;
            default -> node.isText();
        };
    }

    /// Lists what is offered at a step: what a path may end at or go on through, whose name holds the filter's
    /// text, whatever its case, in the schema's order.
    ///
    /// @param nodes  What the schema allows at the step.
    /// @param kind   What the path must lead to.
    /// @param filter The quick filter's text, or null.
    /// @return What is offered.
    public static List<TargetSchemaNode> offered(final List<TargetSchemaNode> nodes,
                                                 final SchemaPathKind kind,
                                                 final String filter) {
        final String wanted = NullSafe.trim(filter).toLowerCase();
        final List<TargetSchemaNode> offered = new ArrayList<>();
        for (final TargetSchemaNode node : NullSafe.list(nodes)) {
            if ((canEnd(node, kind) || node.isHolds()) && node.getName().toLowerCase().contains(wanted)) {
                offered.add(node);
            }
        }
        return offered;
    }

    /// @param node An element or attribute the schema allows.
    /// @return What it holds, in words, e.g. "A date and time" or "Text, and more inside".
    public static String holds(final TargetSchemaNode node) {
        final String text = node.isDateTime()
                ? "A date and time"
                : "Text";
        if (node.isText() && node.isHolds()) {
            return text + ", and more inside";
        }
        if (node.isText()) {
            return text;
        }
        return node.isHolds()
                ? "More inside"
                : "Nothing";
    }

    /// @param node An element or attribute the schema allows.
    /// @return Its name as a path's step shows it, after an `@` where it is an attribute.
    public static String name(final TargetSchemaNode node) {
        return node.step();
    }

    /// @param records The elements a record may be, e.g. `[Event]`.
    /// @return The first step of the trail, which stands for the record: its name, the names it may have, or
    ///         "Record" where the schema doesn't say.
    public static String record(final List<String> records) {
        return NullSafe.isEmptyCollection(records)
                ? "Record"
                : String.join(" or ", records);
    }

    // A name, or an attribute's name after an @: a letter or underscore, then letters, digits, _ . or -
    private static boolean isStep(final String step) {
        final String name = step.startsWith("@")
                ? step.substring(1)
                : step;
        if (name.isEmpty()) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            final boolean letter = Character.isLetter(c) || c == '_';
            if (!(letter || (i > 0 && (Character.isDigit(c) || c == '.' || c == '-')))) {
                return false;
            }
        }
        return true;
    }
}
