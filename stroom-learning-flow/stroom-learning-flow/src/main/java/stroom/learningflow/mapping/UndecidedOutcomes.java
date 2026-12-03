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

import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.scoring.Leaves;
import stroom.learningflow.scoring.MarkerScorer;

import net.sf.saxon.s9api.XdmNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Finds a code the mapping copies or drops where the event leaves a yes-or-no element empty, such as an
/// `outcome` of `success` copied into `Outcome/Description` while `Outcome/Success` is left out.
///
/// A yes-or-no element left out is not neutral: event-logging says a missing `Success` means true. A
/// mapping that never decides it, and copies the field that says how the event went as text, writes every
/// record as a success. A sample that held only `success` cannot show the fault; a stream holding `failure`
/// is then served as successful logons, and nothing relearns, because no table reads the field. The held-out
/// runs found exactly this.
///
/// It is found by experiment, as [MarkerScorer] does: each field of the sample is changed to a marker and
/// the mapping read again. A field is *decided* where the change reaches a table the record's event uses,
/// or changes the record's kind; a decided field is fine, since a value the sample did not hold relearns.
/// An undecided field is reported only where its values look like codes (a few short words, repeated) and
/// the record's event leaves a yes-or-no element empty below a branch it writes, and either:
///
/// - the marker lands beside that element, under the same parent (`Outcome/Description` beside
///   `Outcome/Success`): the mapping put the field where the decision belongs, as text; or
/// - the marker lands in no element of its own (only in data the mapping passes on, or nowhere), and the
///   field is named after the element or its parent (`outcome` for `Outcome/Success`).
///
/// Both are narrow on purpose, because the report refuses the mapping: a field that only happens to look
/// like a code, such as a host name, is copied into an element of its own somewhere else and is left alone.
final class UndecidedOutcomes {

    /// The most records changed, so that the check costs a bounded number of evaluations.
    private static final int MOST_DOCUMENTS = 30;
    /// The most distinct values a field of codes holds in a sample.
    private static final int MOST_CODES = 5;
    private static final Pattern CODE = Pattern.compile("\\p{L}[\\p{L}_-]{0,23}");
    private static final Pattern NUMBERED = Pattern.compile("\\[\\d+]");
    private static final Pattern NAMED = Pattern.compile("\\[@(?:name|key)='([^']*)']");
    private static final String DATA = "Data";

    private UndecidedOutcomes() {
    }

    /// Finds the undecided codes.
    ///
    /// @param mapping A mapping that has passed every other check against the sample.
    /// @param profile The target schema's profile.
    /// @param sample  The sample's documents.
    /// @return One problem per field found.
    static List<MappingProblem> find(final Mapping mapping,
                                     final TargetProfile profile,
                                     final List<String> sample) {
        final MappingProbe probe = new MappingProbe(mapping);
        final List<String> documents = sample.subList(0, Math.min(MOST_DOCUMENTS, sample.size()));
        final Map<String, List<String>> values = values(documents);
        final Set<String> decided = new LinkedHashSet<>();
        final Map<String, String> found = new LinkedHashMap<>();
        for (final String document : documents) {
            final List<XdmNode> records = probe.records(document);
            final List<MappingProbe.Read> before = records.stream().map(probe::read).toList();
            for (final String path : Leaves.fields(document).keySet()) {
                final String field = NUMBERED.matcher(path).replaceAll("");
                if (decided.contains(field) || !codes(values.getOrDefault(field, List.of()))) {
                    continue;
                }
                final Optional<String> changed = Leaves.withField(document, path, MarkerScorer.MARKER);
                if (changed.isEmpty()) {
                    continue;
                }
                final List<XdmNode> after = probe.records(changed.get());
                if (after.size() != before.size()) {
                    decided.add(field);
                    continue;
                }
                for (int i = 0; i < after.size(); i++) {
                    final MappingProbe.Read was = before.get(i);
                    final MappingProbe.Read now = probe.read(after.get(i));
                    if (reaches(probe, was, now)) {
                        decided.add(field);
                        found.remove(field);
                        break;
                    }
                    open(probe, profile, now, name(field)).ifPresent(problem -> found.putIfAbsent(field, problem));
                }
            }
        }
        final List<MappingProblem> problems = new ArrayList<>();
        found.forEach((field, message) -> {
            if (!decided.contains(field)) {
                problems.add(new MappingProblem(MappingProblem.pointer("event"), message));
            }
        });
        return problems;
    }

    /// Whether a changed field decides something: the record's kind, or a table its event uses.
    private static boolean reaches(final MappingProbe probe,
                                   final MappingProbe.Read was,
                                   final MappingProbe.Read now) {
        if (was.kind() != now.kind()) {
            return true;
        }
        final Set<String> used = probe.tablesUsedBy(probe.eventOf(now.kind()));
        return now.inputs().entrySet().stream()
                .anyMatch(input -> used.contains(input.getKey()) && marked(input.getValue()));
    }

    /// Where a changed record's event leaves a yes-or-no element empty and the marker lands beside it, or
    /// lands nowhere of its own while the field is named after it, says so.
    private static Optional<String> open(final MappingProbe probe,
                                         final TargetProfile profile,
                                         final MappingProbe.Read read,
                                         final String field) {
        final Map<String, Slot> event = probe.eventOf(read.kind());
        if (event.isEmpty()) {
            return Optional.empty();
        }
        final List<String> empty = emptyBooleans(profile, event.keySet());
        if (empty.isEmpty()) {
            return Optional.empty();
        }
        final List<String> landed = new ArrayList<>();
        event.forEach((path, slot) -> {
            if (!slot.isRemaining()) {
                probe.evaluate(slot.expression(), read.record(), read.bound())
                        .map(MappingProbe::string)
                        .filter(UndecidedOutcomes::marked)
                        .ifPresent(ignored -> landed.add(path));
            }
        });
        for (final String yesNo : empty) {
            final String parent = parent(yesNo);
            final Optional<String> beside = landed.stream().filter(path -> parent.equals(parent(path))).findFirst();
            if (beside.isPresent()) {
                return Optional.of(message(field, yesNo, "copies it as text into " + beside.get()));
            }
            final boolean typed = landed.stream().anyMatch(path -> !List.of(path.split("/")).contains(DATA));
            if (!typed && (field.equalsIgnoreCase(last(yesNo)) || field.equalsIgnoreCase(last(parent)))) {
                return Optional.of(message(field, yesNo, landed.isEmpty()
                        ? "does not write it"
                        : "passes it on only as data"));
            }
        }
        return Optional.empty();
    }

    /// The yes-or-no elements an event could hold but leaves empty: children and grandchildren of the
    /// elements it writes into, below the first step (e.g. `Authenticate/Outcome/Success` for an event that
    /// writes `EventDetail/Authenticate/Action`). Where the event writes one yes-or-no element under a parent,
    /// the parent's others are not empty in this sense: an `Outcome` whose `Success` is written is decided.
    private static List<String> emptyBooleans(final TargetProfile profile, final Set<String> written) {
        final Set<String> empty = new LinkedHashSet<>();
        for (final String path : written) {
            final String[] steps = path.split("/");
            for (int i = 1; i < steps.length - 1; i++) {
                if (TargetProfile.isChosen(steps[i])) {
                    break;
                }
                final String at = String.join("/", List.of(steps).subList(0, i + 1));
                for (final String child : profile.childOrder(steps[i])) {
                    if (profile.isBoolean(child)) {
                        empty.add(at + "/" + child);
                    }
                    for (final String grandchild : profile.childOrder(child)) {
                        if (profile.isBoolean(grandchild)) {
                            empty.add(at + "/" + child + "/" + grandchild);
                        }
                    }
                }
            }
        }
        // One yes-or-no written under a parent decides it: an Outcome with Success needs no Permitted
        final Set<String> decided = new LinkedHashSet<>();
        for (final String yesNo : empty) {
            if (written.contains(yesNo)) {
                decided.add(parent(yesNo));
            }
        }
        empty.removeIf(yesNo -> written.contains(yesNo) || decided.contains(parent(yesNo)));
        return List.copyOf(empty);
    }

    /// Each field's values across the sample, keyed by its path with the record numbers taken out.
    private static Map<String, List<String>> values(final List<String> documents) {
        final Map<String, List<String>> values = new LinkedHashMap<>();
        for (final String document : documents) {
            Leaves.fields(document).forEach((path, value) -> values
                    .computeIfAbsent(NUMBERED.matcher(path).replaceAll(""), ignored -> new ArrayList<>())
                    .add(value.strip()));
        }
        return values;
    }

    /// Whether a field's values look like codes: short words, a few of them, at least one repeated.
    private static boolean codes(final List<String> values) {
        if (values.size() < 2 || !values.stream().allMatch(value -> CODE.matcher(value).matches())) {
            return false;
        }
        final long distinct = values.stream().map(value -> value.toLowerCase(Locale.ROOT)).distinct().count();
        return distinct <= MOST_CODES && distinct < values.size();
    }

    private static String message(final String field, final String yesNo, final String what) {
        return "The field " + field + " holds codes, and the mapping " + what + " while the event leaves " + yesNo
               + " empty. An empty " + last(yesNo) + " is read as true, so a record whose " + field + " says "
               + "otherwise would be served as if it said yes, and nothing would relearn, because no table "
               + "reads " + field + ". If " + field + " says how the event went, read it through a table into "
               + yesNo + ", with a row for each value the sample holds; a value the sample did not hold then "
               + "holds the stream for relearning.";
    }

    /// The field's own name: the `name` or `key` that names it, or its last element.
    private static String name(final String field) {
        final Matcher matcher = NAMED.matcher(field);
        String name = null;
        while (matcher.find()) {
            name = matcher.group(1);
        }
        if (name != null) {
            return name;
        }
        final String[] steps = field.split("/");
        for (int i = steps.length - 1; i >= 0; i--) {
            if (!steps[i].startsWith("@") && !steps[i].endsWith("()")) {
                return steps[i];
            }
        }
        return field;
    }

    private static boolean marked(final String value) {
        return value != null && value.toUpperCase(Locale.ROOT).contains(MarkerScorer.MARKER);
    }

    private static String parent(final String path) {
        final int slash = path.lastIndexOf('/');
        return slash < 0
                ? ""
                : path.substring(0, slash);
    }

    private static String last(final String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
