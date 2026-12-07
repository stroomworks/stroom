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

import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.scoring.ContentModels;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/// What a target schema allows a mapping's event to hold, read from the schema's own XSD: which paths exist,
/// what order an element's children must be written in, and which children are required.
///
/// The slots of a mapping's event are paths below the schema's record element, e.g.
/// `EventDetail/Authenticate/Action` below `Event`. Reading them from the XSD, rather than listing them by
/// hand, means a mapping can be checked against whichever version of event-logging (or other schema) the
/// Learning Flow document names, and the compiled stylesheet writes children in the order that version
/// requires.
///
/// Where an element's name is declared in several places with different contents, the profile treats the
/// name as one element holding the union of their children: it accepts a little more than the schema does,
/// and the schema conformance check, which validates the compiled output for real, catches the rest.
public final class TargetProfile {

    /// How deep below the record element the profile looks for an example or a date and time.
    private static final int MOST_DEPTH = 6;

    /// An attribute step: @ and a plain name, with nothing an attribute value template would evaluate.
    private static final Pattern ATTRIBUTE = Pattern.compile("@[A-Za-z_][\\w.-]*");

    private final TargetSchema schema;
    private final ContentModels models;
    private final String record;

    private TargetProfile(final TargetSchema schema, final ContentModels models, final String record) {
        this.schema = schema;
        this.models = models;
        this.record = record;
    }

    /// Reads a target schema's profile.
    ///
    /// @param schema The target schema.
    /// The record element is the first child of the root that the root may hold more than one of, since the
    /// root holds one per record; where none repeats, it is the root's first child. Event-logging 4's
    /// `Events` holds an optional `SharingData` before its `Event`s, and taking the first child would make
    /// every record a `SharingData`.
    ///
    /// @return The profile, or empty where the schema's root holds no element that could be a record.
    public static Optional<TargetProfile> of(final TargetSchema schema) {
        Objects.requireNonNull(schema);
        final ContentModels models = new ContentModels(List.of(schema.text()));
        final List<String> repeating = models.repeatingChildrenOf(schema.rootElement());
        final List<String> records = repeating.isEmpty()
                ? models.childrenOf(schema.rootElement())
                : repeating;
        return records.isEmpty()
                ? Optional.empty()
                : Optional.of(new TargetProfile(schema, models, records.getFirst()));
    }

    /// @return The schema this profile is of.
    public TargetSchema schema() {
        return schema;
    }

    /// @return The element the root holds one of per record, e.g. `Event`.
    public String record() {
        return record;
    }

    /// Checks that a slot's path exists in the schema and ends where text may be written.
    ///
    /// A step written `{$name}` is an element chosen by a table, and is accepted here; the table's values
    /// are checked against the schema by [MappingValidator]. A last step written `@name` is an attribute,
    /// and is accepted too, because the profile does not read attribute declarations.
    ///
    /// @param path A path below the record element, e.g. `EventDetail/Authenticate/Action`.
    /// @return What is wrong with it, or empty where it exists.
    public Optional<String> problem(final String path) {
        final String[] steps = path.split("/", -1);
        String parent = record;
        for (int i = 0; i < steps.length; i++) {
            final String step = steps[i];
            if (step.isEmpty()) {
                return Optional.of("\"" + path + "\" has an empty step. Write the path from inside " + record
                                   + ", e.g. \"EventDetail/TypeId\", with no leading or doubled '/'.");
            }
            if (step.startsWith("@") && i == steps.length - 1) {
                return ATTRIBUTE.matcher(step).matches()
                        ? Optional.empty()
                        : Optional.of("\"" + step + "\" is not an attribute name. An attribute step is @ "
                                      + "followed by a plain name, e.g. \"@Name\".");
            }
            if (isChosen(step)) {
                return Optional.empty();
            }
            final List<String> children = models.childrenOf(parent);
            if (!children.contains(step)) {
                return Optional.of(unknown(path, parent, step, children));
            }
            parent = step;
        }
        // A slot holds text, so its element must be one that holds text, not one that holds elements
        final List<String> children = models.childrenOf(parent);
        if (!children.isEmpty()) {
            return Optional.of("\"" + path + "\" ends at " + parent + ", which holds elements, not text. Write "
                               + "a path to the child that holds the value: " + parent + " may hold "
                               + String.join(", ", children.subList(0, Math.min(8, children.size()))) + ".");
        }
        return Optional.empty();
    }

    /// @param element An element's local name.
    /// @return Its children in the order the schema requires them; empty where it has none.
    public List<String> childOrder(final String element) {
        return models.childrenOf(element);
    }

    /// @param element An element's local name.
    /// @return The children it must have, in schema order.
    public List<String> requiredChildren(final String element) {
        return models.requiredChildrenOf(element);
    }

    /// @param element An element's local name.
    /// @return The options of each choice it must make, e.g. `[Device, Door]` for `EventSource`.
    public List<List<String>> requiredChoices(final String element) {
        return models.requiredChoicesOf(element);
    }

    /// @param element An element's local name.
    /// @return Whether it holds a yes or no (`xs:boolean`), e.g. `Success`.
    public boolean isBoolean(final String element) {
        return models.isBoolean(element);
    }

    /// @param element An element's local name.
    /// @return Whether it holds a date and time (`xs:dateTime`), e.g. `TimeCreated`.
    public boolean isDateTime(final String element) {
        return models.isDateTime(element);
    }

    /// Says what the schema declares at one path below the record element: the values it allows, whether
    /// it holds a date and time or a yes or no, and its documentation. Unlike [#isBoolean] and
    /// [#isDateTime], this follows the path, so an `Action` in one branch is not given another branch's
    /// values.
    ///
    /// @param path A path below the record element, e.g. `EventDetail/Authenticate/Action`.
    /// @return What is declared there, or empty where the schema declares no such path.
    public Optional<ContentModels.Declared> declaredAt(final String path) {
        return models.declaredAt(record, List.of(path.split("/")));
    }

    /// The paths below the record element that end at a date and time, nearest first, e.g.
    /// `EventTime/TimeCreated`, for where a mapping's time may go.
    ///
    /// @return The paths; empty where the schema has none.
    public List<String> dateTimePaths() {
        final List<String> paths = new ArrayList<>();
        dateTimePaths(record, "", 0, new HashSet<>(), paths);
        return paths;
    }

    private void dateTimePaths(final String element,
                               final String path,
                               final int depth,
                               final Set<String> visited,
                               final List<String> paths) {
        if (depth > MOST_DEPTH || !visited.add(element)) {
            return;
        }
        for (final String child : models.childrenOf(element)) {
            final String at = path.isEmpty()
                    ? child
                    : path + "/" + child;
            if (models.isDateTime(child)) {
                paths.add(at);
            }
        }
        for (final String child : models.childrenOf(element)) {
            dateTimePaths(child, path.isEmpty()
                    ? child
                    : path + "/" + child, depth + 1, visited, paths);
        }
        visited.remove(element);
    }

    /// A path below the record element that ends where text may be written, following each element's
    /// first child, e.g. `EventTime/TimeCreated`: an example of an output path in this schema.
    ///
    /// @return The path, or empty where the record element holds nothing.
    public Optional<String> examplePath() {
        final List<String> steps = new ArrayList<>();
        String element = record;
        while (steps.size() <= MOST_DEPTH) {
            final List<String> children = models.childrenOf(element);
            if (children.isEmpty()) {
                break;
            }
            element = children.getFirst();
            steps.add(element);
        }
        return steps.isEmpty()
                ? Optional.empty()
                : Optional.of(String.join("/", steps));
    }

    /// @param step A path step.
    /// @return Whether it is an element chosen by a table, written `{$name}`.
    public static boolean isChosen(final String step) {
        return step.startsWith("{$") && step.endsWith("}");
    }

    private String unknown(final String path,
                           final String parent,
                           final String step,
                           final List<String> children) {
        if (children.isEmpty()) {
            return "\"" + path + "\" is not in the target schema: " + parent + " holds text, not \"" + step
                   + "\".";
        }
        return "\"" + path + "\" is not in the target schema: " + parent + " has no \"" + step + "\". It may "
               + "hold " + String.join(", ", nearest(step, children)) + ".";
    }

    /// The children whose names are closest to a step that is not one of them, so that a misspelt
    /// `Hostname` is answered with `HostName` first.
    private static List<String> nearest(final String step, final List<String> children) {
        final List<String> sorted = new ArrayList<>(children);
        sorted.sort(Comparator.comparingInt(child -> distance(step.toLowerCase(), child.toLowerCase())));
        return sorted.subList(0, Math.min(8, sorted.size()));
    }

    private static int distance(final String a, final String b) {
        final int[] previous = new int[b.length() + 1];
        final int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                final int cost = a.charAt(i - 1) == b.charAt(j - 1)
                        ? 0
                        : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            System.arraycopy(current, 0, previous, 0, current.length);
        }
        return previous[b.length()];
    }
}
