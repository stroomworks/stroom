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

import stroom.learningflow.scoring.ContentModels.Declared;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/// Lists, for the mapping question, the paths in the target schema that a mapping's `output` may write, one
/// per line, each with what the model needs to use it: whether it is required, the values the schema
/// allows, whether it holds a date and time or a yes or no, and what it is for.
///
/// A mapping writes only the values; Stroom writes the root, the record element and every element in
/// schema order. So the model is told where values go rather than how the schema is built: the content
/// models a stylesheet needs are left out.
///
/// Which paths are listed:
///
/// - every path the record element requires, always;
/// - where the schema's guidance names paths ([TargetGuidance]), those, in its order of importance;
/// - otherwise the paths nearest the record element, until the budget runs out.
///
/// Each element above a listed path that must hold exactly one of several elements (event-logging's
/// `EventDetail` and its branches) gets a line saying so, since a flat list cannot show that its paths
/// exclude one another.
public final class TargetPaths {

    /// The most lines listed, so that a large schema cannot crowd out the sample and the feedback.
    static final int LINES = 60;
    /// The most characters listed, for the same reason.
    static final int BUDGET = 6_000;

    /// How deep below the record element the generated list looks.
    private static final int MOST_DEPTH = 6;
    /// The most paths the generated list reads before it chooses, against a schema that branches widely.
    private static final int MOST_PATHS = 5_000;
    private static final int VALUES_SHOWN = 8;
    /// The most characters of a path's own documentation shown, where the guidance names no paths.
    private static final int DOCUMENTATION_LIMIT = 160;
    /// Words a full stop ends without ending the sentence.
    private static final Set<String> ABBREVIATIONS = Set.of("e.g", "i.e", "eg", "ie", "etc", "cf", "vs");

    private final TargetProfile profile;
    private final TargetGuidance guidance;
    private final String timePath;
    /// Whether the generated list could not read every path the schema allows.
    private boolean truncated;

    private TargetPaths(final TargetProfile profile, final TargetGuidance guidance, final String timePath) {
        this.profile = profile;
        this.guidance = guidance;
        this.timePath = timePath;
    }

    /// Lists the paths a mapping may write in a target schema, with a sentence before them saying how to
    /// read the list.
    ///
    /// @param profile  The target's profile.
    /// @param guidance The target's guidance, which may be empty.
    /// @param timePath The path that a mapping's `time` fills itself, e.g. event-logging's
    ///                 `EventTime/TimeCreated`; null where `time` names the path it fills.
    /// @return The passage.
    public static String of(final TargetProfile profile, final TargetGuidance guidance, final String timePath) {
        return new TargetPaths(profile, guidance, timePath).render();
    }

    private String render() {
        final List<Line> candidates = new ArrayList<>();
        required(profile.record(), new ArrayList<>(), new HashSet<>(), candidates);
        final boolean annotated = !guidance.paths().isEmpty();
        final List<Line> rest = annotated
                ? annotated()
                : generated();
        final Map<String, Line> chosen = new LinkedHashMap<>();
        int characters = 0;
        boolean complete = !annotated && !truncated;
        for (final Line line : concat(candidates, rest)) {
            if (chosen.containsKey(line.key())) {
                continue;
            }
            final List<Line> withChoices = new ArrayList<>(choicesAbove(line, chosen));
            withChoices.add(line);
            final int cost = withChoices.stream().mapToInt(added -> added.text().length() + 1).sum();
            if (chosen.size() + withChoices.size() > LINES || characters + cost > BUDGET) {
                complete = false;
                break;
            }
            withChoices.forEach(added -> chosen.put(added.key(), added));
            characters += cost;
        }
        final List<Line> lines = new ArrayList<>(chosen.values());
        lines.sort(Comparator.comparing(Line::steps, this::schemaOrder).thenComparingInt(Line::rank));

        final String record = "<" + profile.record() + ">";
        final StringBuilder text = new StringBuilder("The paths below ").append(record)
                .append(" that \"output\" may write, in schema order. \"required\" marks a path every ")
                .append(record).append(" must have, and \"required in X\" one that must be written wherever "
                                       + "anything in X is.");
        if (lines.stream().anyMatch(line -> line.text().contains(" ["))) {
            text.append(" [ | ] are the only values the schema allows.");
        }
        if (lines.stream().anyMatch(line -> line.rank() == 0)) {
            text.append(" A line for an element that holds others says what it is for.");
        }
        for (final Line line : lines) {
            text.append("\n- ").append(line.text());
        }
        if (!complete) {
            text.append("\nThe schema allows more than is listed. Write another path only where none of these "
                        + "fits; where a path is wrong, Stroom says what each step may hold.");
        }
        return text.toString();
    }

    // Adds a line for each path the record element requires, following required children only
    private void required(final String element,
                         final List<String> steps,
                         final Set<String> onPath,
                         final List<Line> into) {
        if (steps.size() > MOST_DEPTH || !onPath.add(element)) {
            return;
        }
        if (profile.childOrder(element).isEmpty()) {
            if (!steps.isEmpty()) {
                into.add(leaf(List.copyOf(steps)));
            }
        } else {
            for (final String child : profile.requiredChildren(element)) {
                steps.add(child);
                required(child, steps, onPath, into);
                steps.removeLast();
            }
        }
        onPath.remove(element);
    }

    // The paths the guidance names that the schema has, in the guidance's order. The schema must have the
    // path itself, not only elements of the same names elsewhere, and the mapping's checks must accept it. A
    // path that ends at an element holding others is listed only where the guidance says what it is for
    private List<Line> annotated() {
        final List<Line> lines = new ArrayList<>();
        for (final TargetGuidance.PathNote note : guidance.paths()) {
            final List<String> steps = List.of(note.path().split("/"));
            if (profile.declaredAt(note.path()).isEmpty()) {
                continue;
            }
            if (profile.problem(note.path()).isEmpty()) {
                lines.add(leaf(steps));
            } else if (note.text() != null) {
                lines.add(new Line(steps, 0, note.path() + ": " + note.text()));
            }
        }
        return lines;
    }

    // Every path the schema allows, nearest the record element first
    private List<Line> generated() {
        final List<List<String>> paths = new ArrayList<>();
        leaves(profile.record(), new ArrayList<>(), new HashSet<>(), paths);
        paths.sort(Comparator.comparingInt(List::size));
        final List<Line> lines = new ArrayList<>();
        for (final List<String> steps : paths) {
            lines.add(leaf(steps));
        }
        return lines;
    }

    private void leaves(final String element,
                        final List<String> steps,
                        final Set<String> onPath,
                        final List<List<String>> into) {
        if (into.size() >= MOST_PATHS) {
            truncated = true;
            return;
        }
        final List<String> children = profile.childOrder(element);
        if (children.isEmpty()) {
            if (!steps.isEmpty()) {
                into.add(List.copyOf(steps));
            }
            return;
        }
        if (steps.size() >= MOST_DEPTH) {
            truncated = true;
            return;
        }
        onPath.add(element);
        for (final String child : children) {
            if (onPath.contains(child)) {
                // A schema that nests an element in itself would otherwise be followed for ever
                truncated = true;
                continue;
            }
            steps.add(child);
            leaves(child, steps, onPath, into);
            steps.removeLast();
        }
        onPath.remove(element);
    }

    // A line for each element above a path, not already listed, that must hold exactly one of several
    private List<Line> choicesAbove(final Line line, final Map<String, Line> chosen) {
        final List<Line> lines = new ArrayList<>();
        for (int depth = 0; depth < line.steps().size(); depth++) {
            final List<String> above = line.steps().subList(0, depth);
            final String key = "1:" + String.join("/", above) + "#";
            if (chosen.containsKey(key + 0)) {
                continue;
            }
            final String element = above.isEmpty()
                    ? profile.record()
                    : above.getLast();
            final List<List<String>> choices = profile.requiredChoices(element);
            for (int i = 0; i < choices.size(); i++) {
                final String where = above.isEmpty()
                        ? "<" + profile.record() + ">"
                        : String.join("/", above);
                lines.add(new Line(List.copyOf(above), 1, where + " holds exactly one of: "
                                                         + String.join(", ", choices.get(i)), key + i));
            }
        }
        return lines;
    }

    // A line for a path to write. What it is for comes from the guidance; where the guidance names no paths
    // at all, from the first sentence of the schema's own documentation of it
    private Line leaf(final List<String> steps) {
        final String path = String.join("/", steps);
        final Optional<Declared> declared = profile.declaredAt(path);
        final String note = guidance.paths().isEmpty()
                ? declared.map(Declared::documentation).map(TargetPaths::firstSentence).orElse(null)
                : guidance.noteOn(path).orElse(null);
        final List<String> qualities = new ArrayList<>();
        requiredness(steps).ifPresent(qualities::add);
        if (declared.map(Declared::dateTime).orElse(false)) {
            qualities.add(path.equals(timePath)
                    ? "date and time; \"time\" fills it, so leave it out of \"output\""
                    : timePath == null
                            ? "date and time; name it as \"time\"'s \"to\""
                            : "date and time");
        }
        if (declared.map(Declared::bool).orElse(false)) {
            qualities.add("true or false");
        }
        final StringBuilder text = new StringBuilder(path);
        if (!qualities.isEmpty()) {
            text.append(" (").append(String.join("; ", qualities)).append(")");
        }
        final List<String> values = declared.map(Declared::values).orElse(List.of());
        if (!values.isEmpty()) {
            text.append(" [").append(String.join(" | ", values.size() > VALUES_SHOWN
                    ? values.subList(0, VALUES_SHOWN)
                    : values)).append(values.size() > VALUES_SHOWN
                    ? " | …]"
                    : "]");
        }
        if (note != null) {
            text.append(": ").append(note);
        }
        return new Line(steps, 2, text.toString());
    }

    // "required" where every step is required from the record element down; "required in X" where the
    // path is required only once X, the nearest step that is not, is written; nothing where its last step
    // is optional
    private Optional<String> requiredness(final List<String> steps) {
        String parent = profile.record();
        int lastOptional = -1;
        for (int i = 0; i < steps.size(); i++) {
            if (!profile.requiredChildren(parent).contains(steps.get(i))) {
                lastOptional = i;
            }
            parent = steps.get(i);
        }
        if (lastOptional < 0) {
            return Optional.of("required");
        }
        if (lastOptional < steps.size() - 1) {
            return Optional.of("required in " + String.join("/", steps.subList(0, lastOptional + 1)));
        }
        return Optional.empty();
    }

    // Orders paths as the schema orders their elements: a step's place among its parent's children, a path
    // before the paths below it
    private int schemaOrder(final List<String> a, final List<String> b) {
        String parent = profile.record();
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            if (!a.get(i).equals(b.get(i))) {
                final List<String> order = profile.childOrder(parent);
                final int byPlace = Integer.compare(place(order, a.get(i)), place(order, b.get(i)));
                return byPlace != 0
                        ? byPlace
                        : a.get(i).compareTo(b.get(i));
            }
            parent = a.get(i);
        }
        return Integer.compare(a.size(), b.size());
    }

    private static int place(final List<String> order, final String step) {
        final int place = order.indexOf(step);
        return place < 0
                ? Integer.MAX_VALUE
                : place;
    }

    // The documentation's first sentence: up to the first full stop that is followed by a capital letter and
    // does not end an abbreviation such as "e.g.", which event-logging's documentation uses often
    private static String firstSentence(final String documentation) {
        int end = -1;
        for (int at = documentation.indexOf(". "); at >= 0; at = documentation.indexOf(". ", at + 1)) {
            final String word = documentation.substring(documentation.lastIndexOf(' ', at) + 1, at)
                    .toLowerCase(Locale.ROOT);
            final boolean capitalFollows = at + 2 < documentation.length()
                                           && Character.isUpperCase(documentation.charAt(at + 2));
            if (capitalFollows && !ABBREVIATIONS.contains(word)) {
                end = at;
                break;
            }
        }
        final String sentence = end < 0
                ? documentation
                : documentation.substring(0, end + 1);
        return sentence.length() <= DOCUMENTATION_LIMIT
                ? sentence
                : sentence.substring(0, DOCUMENTATION_LIMIT) + "…";
    }

    private static List<Line> concat(final List<Line> first, final List<Line> second) {
        final List<Line> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }


    // --------------------------------------------------------------------------------


    /// One line of the list.
    ///
    /// @param steps The path it is about.
    /// @param rank  Where it goes among lines about the same path: what an element is for (0), the choice it
    ///              makes (1), a path to write (2).
    /// @param text  The line, without its bullet.
    /// @param key   What makes it distinct from the other lines.
    private record Line(List<String> steps, int rank, String text, String key) {

        Line(final List<String> steps, final int rank, final String text) {
            this(steps, rank, text, rank + ":" + String.join("/", steps));
        }
    }
}
