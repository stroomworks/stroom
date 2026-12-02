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

import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.ScorerParameters;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The marker scorer, which asks what a translation does with a value its sample did not hold.
///
/// A translation is learned from a sample and then serves every stream after it, so the values it will meet
/// include ones the sample did not have: a new action, a new event type, a new firewall verdict. The
/// learning runs show that a translation often gives such a value the meaning of one it has seen, and writes
/// a valid event that says something false: an unknown action becomes a successful logon, a `REJECT` rule
/// becomes Permit. Nothing downstream catches that, because the event is valid.
///
/// The scorer finds this by experiment, without knowing how the translation is written:
///
/// 1. It runs the candidate over each record of the sample and reads each record's fields and its events
///    ([Leaves]).
/// 2. For each **categorical** field (one with a few values, each seen more than once, and not all numbers),
///    it looks for the parts of the event that the field *decides*: parts that are the same for every
///    record with a given value of the field, and differ between values. `Authenticate/Action` is decided
///    by the action field when every `LOGON` record gives `Logon` and every `LOGOFF` record `Logoff`.
/// 3. It sets that field of one record to a marker no stream will hold, and runs the candidate again.
/// 4. If an event still comes out, and a part the field decides holds the value it has for one of the
///    values the sample did hold, the translation has made a silent decision about a value it has never
///    seen. Declaring the record skipped, failing it, or carrying the marker through are all fine.
///
/// A field whose values are all numbers is left alone only where what it decides looks like a range rule
/// (at least three values, and every part it decides changes at most once as the number rises), because a
/// translation may rightly generalise one: an HTTP status it has not seen is still a failure if it is 400 or
/// more. Numeric codes such as event IDs are tested like any others. A part of the event counts as a copy of
/// the field, not a decision about it, only where it equals the field's value exactly: a copy that changes the
/// value's case still carries the marker, so it is never taken for a silent decision.
///
/// It runs only where the candidate can be run again ([Attempted#rerun]), on a stylesheet that writes
/// events, so it says nothing about a parser or a served fragment.
public final class MarkerScorer implements Scorer {

    /// The value put into a field. No stream will hold it, and it is easy to recognise in an event.
    public static final String MARKER = "ZZUNSEEN7F3A";

    private static final ElementId MARKERS = new ElementId("Markers");
    /// The most records of the sample that are run, so that the check costs a bounded number of runs.
    private static final int MOST_RECORDS = 100;
    /// A field with more values than this is not categorical: it is an identifier, a time or free text.
    private static final int MOST_VALUES = 20;
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
    private static final Pattern NAMED_FIELD = Pattern.compile(
            ".*\\[@(?:name|key)='([^']*)'](?:/@value|/text\\(\\))");

    @Override
    public Check type() {
        return Check.MARKERS;
    }

    @Override
    public Optional<Score> score(final ScorerParameters parameters,
                                 final Attempted step,
                                 final TargetSchema target) {
        final Rerun rerun = step.rerun();
        if (rerun == null || step.parser() || !XsltStep.ELEMENT_TYPE.equals(step.elementType())) {
            return Optional.empty();
        }
        final List<String> records = rerun.records().subList(0, Math.min(MOST_RECORDS, rerun.records().size()));
        // One session for the whole pass: on a node each compile builds a pipeline
        try (Rerun.Session session = rerun.open()) {
            return score(records, session);
        }
    }

    private Optional<Score> score(final List<String> records, final Rerun.Session session) {
        final List<Sampled> sampled = new ArrayList<>();
        for (final String record : records) {
            final StepResult result = session.run(record);
            final Optional<Map<String, String>> events = result.passed()
                    ? Leaves.events(result.output())
                    : Optional.empty();
            if (events.isPresent()) {
                sampled.add(new Sampled(record, Leaves.fields(record), events.get()));
            }
        }
        if (sampled.isEmpty()) {
            return Optional.empty();
        }
        int decisions = 0;
        final List<StoredError> findings = new ArrayList<>();
        for (final String field : fieldsOf(sampled)) {
            final Optional<Decision> decision = decision(field, sampled).flatMap(found -> causal(found, session));
            if (decision.isEmpty()) {
                continue;
            }
            decisions++;
            final Optional<String> finding = tryUnseen(decision.get(), session);
            finding.ifPresent(message -> findings.add(
                    new StoredError(Severity.WARNING, null, MARKERS, message)));
        }
        if (decisions == 0) {
            return Optional.empty();
        }
        return Optional.of(new Score(type(), (double) (decisions - findings.size()) / decisions, findings));
    }

    /// @return Every field any sampled record has, in the order they are first met.
    private static Set<String> fieldsOf(final List<Sampled> sampled) {
        final Set<String> fields = new LinkedHashSet<>();
        for (final Sampled record : sampled) {
            fields.addAll(record.fields().keySet());
        }
        return fields;
    }

    /// Works out whether a field is categorical and which parts of the events it decides.
    ///
    /// @param field   A field's path.
    /// @param sampled The records that became events.
    /// @return The decision, or empty where the field is not categorical or decides nothing.
    private static Optional<Decision> decision(final String field, final List<Sampled> sampled) {
        final Map<String, List<Sampled>> groups = new LinkedHashMap<>();
        int holding = 0;
        for (final Sampled record : sampled) {
            final String value = record.fields().get(field);
            if (value != null && !value.isBlank()) {
                holding++;
                groups.computeIfAbsent(value, ignored -> new ArrayList<>()).add(record);
            }
        }
        if (groups.size() < 2
            || groups.size() > MOST_VALUES
            || groups.size() >= holding) {
            return Optional.empty();
        }
        final boolean numeric = groups.keySet().stream().allMatch(value -> NUMBER.matcher(value.strip()).matches());
        final Set<String> paths = new LinkedHashSet<>();
        groups.values().forEach(group -> group.forEach(record -> paths.addAll(record.events().keySet())));
        final Map<String, Map<String, String>> decided = new LinkedHashMap<>();
        for (final String path : paths) {
            final Map<String, String> byValue = decidedBy(path, groups);
            if (byValue != null) {
                decided.put(path, byValue);
            }
        }
        if (decided.isEmpty() || (numeric && isRange(decided))) {
            return Optional.empty();
        }
        final Map.Entry<String, List<Sampled>> largest = groups.entrySet().stream()
                .max(Comparator.comparingInt(group -> group.getValue().size()))
                .orElseThrow();
        return Optional.of(new Decision(field, largest.getValue().getFirst(), largest.getKey(), decided));
    }

    /// Whether what a numeric field decides looks like a range rule rather than a list of codes: with at least
    /// three values, every part it decides changes at most once as the number rises. An HTTP status of 400
    /// or more being a failure is such a rule, and a translation may rightly apply it to a status it has not
    /// seen; event IDs 4624, 4634 and 4688 becoming a logon, a logoff and a process are codes, and are tested.
    private static boolean isRange(final Map<String, Map<String, String>> decided) {
        for (final Map<String, String> byValue : decided.values()) {
            if (byValue.size() < 3) {
                return false;
            }
            final List<String> ordered = byValue.keySet().stream()
                    .sorted(Comparator.comparingDouble(value -> Double.parseDouble(value.strip())))
                    .map(byValue::get)
                    .toList();
            int changes = 0;
            for (int i = 1; i < ordered.size(); i++) {
                if (!ordered.get(i).equals(ordered.get(i - 1))) {
                    changes++;
                }
            }
            if (changes > 1) {
                return false;
            }
        }
        return true;
    }

    /// Keeps only the parts of the events that the field really decides, rather than ones that merely
    /// vary with it in the sample. A reason such as `BAD PASSWORD` goes with a failed logon, but the
    /// outcome is decided by the result field, not the reason: changing the reason to another value the
    /// sample held leaves the outcome as it was. So the field of one record is changed to another value the
    /// sample held, and a part is kept only where it then holds what it holds for that value.
    ///
    /// @param decision The field and what varies with it.
    /// @param session  The candidate, compiled.
    /// @return The decision narrowed to what the field decides, or empty where it decides nothing.
    private static Optional<Decision> causal(final Decision decision, final Rerun.Session session) {
        final Map<String, Map<String, String>> decided = decision.decided();
        final String from = decision.value();
        // The other value that moves the most parts, so that one run tests as much as it can
        final String to = decided.values().stream()
                .flatMap(byValue -> byValue.keySet().stream())
                .distinct()
                .filter(value -> !value.equals(from))
                .max(Comparator.comparingLong(value -> decided.values().stream()
                        .filter(byValue -> !Objects.equals(byValue.get(value), byValue.get(from)))
                        .count()))
                .orElse(null);
        if (to == null) {
            return Optional.empty();
        }
        final Optional<Map<String, String>> moved = runWith(decision, to, session);
        if (moved.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, Map<String, String>> kept = new LinkedHashMap<>();
        decided.forEach((path, byValue) -> {
            final String expected = byValue.get(to);
            if (!Objects.equals(expected, byValue.get(from))
                && Objects.equals(expected, moved.get().getOrDefault(path, Leaves.ABSENT))) {
                kept.put(path, byValue);
            }
        });
        return kept.isEmpty()
                ? Optional.empty()
                : Optional.of(new Decision(decision.field(), decision.record(), from, kept));
    }

    /// Runs the candidate over the decision's record with its field set to a value.
    ///
    /// @return The leaves of the events that came out, or empty where none did.
    private static Optional<Map<String, String>> runWith(final Decision decision,
                                                         final String value,
                                                         final Rerun.Session session) {
        final Optional<String> changed = Leaves.withField(decision.record().record(), decision.field(), value);
        if (changed.isEmpty()) {
            return Optional.empty();
        }
        final StepResult result = session.run(changed.get());
        return result.passed()
                ? Leaves.events(result.output())
                : Optional.empty();
    }

    /// Works out whether one part of the events is decided by a field.
    ///
    /// @param path   A path in the events.
    /// @param groups The sampled records, grouped by the field's value.
    /// @return What the part holds for each of the field's values, or null where it is not decided by the
    ///         field: it differs within a group, is the same for every group, or copies the field's value.
    private static Map<String, String> decidedBy(final String path, final Map<String, List<Sampled>> groups) {
        final Map<String, String> byValue = new LinkedHashMap<>();
        for (final Map.Entry<String, List<Sampled>> group : groups.entrySet()) {
            String held = null;
            for (final Sampled record : group.getValue()) {
                final String value = record.events().getOrDefault(path, Leaves.ABSENT);
                if (value.equals(group.getKey())) {
                    // A part that holds the field's own value is a copy of it, not a decision about it; one that
                    // merely contains it (S in Success) may well be a decision
                    return null;
                }
                if (held == null) {
                    held = value;
                } else if (!held.equals(value)) {
                    return null;
                }
            }
            byValue.put(group.getKey(), held);
        }
        return byValue.values().stream().distinct().count() < 2
                ? null
                : byValue;
    }

    /// Puts the marker into the field of one record, runs the candidate again, and sees what it decided.
    ///
    /// @param decision The field and what it decides.
    /// @param session  The candidate, compiled.
    /// @return What is wrong, or empty where the candidate made no silent decision.
    private static Optional<String> tryUnseen(final Decision decision, final Rerun.Session session) {
        final Optional<Map<String, String>> events = runWith(decision, MARKER, session);
        if (events.isEmpty()) {
            return Optional.empty();
        }
        // Report the part whose value says most: one holding text before one that is only an element
        final List<String> paths = new ArrayList<>(decision.decided().keySet());
        paths.sort(Comparator.comparing((String path) -> decision.decided().get(path).values().stream()
                .allMatch(String::isEmpty)).thenComparing(Comparator.naturalOrder()));
        for (final String path : paths) {
            final String now = events.get().getOrDefault(path, Leaves.ABSENT);
            if (Leaves.ABSENT.equals(now) || now.toUpperCase(Locale.ROOT).contains(MARKER)) {
                continue;
            }
            for (final Map.Entry<String, String> seen : decision.decided().get(path).entrySet()) {
                if (Objects.equals(seen.getValue(), now)) {
                    return Optional.of(said(decision.field(), path, now, seen.getKey()));
                }
            }
        }
        return Optional.empty();
    }

    private static String said(final String field, final String path, final String now, final String seen) {
        final String written = now.isEmpty()
                ? "still wrote " + path
                : "still wrote " + path + " as \"" + now + "\"";
        return "Given a value of " + display(field) + " the sample did not hold (" + MARKER + "), the "
               + "translation " + written + ", exactly as it does when " + display(field) + " is \"" + seen
               + "\". A value it has not seen must not be given the meaning of one it has: declare the record "
               + "skipped, or write the value through so that the event says what it really held.";
    }

    /// @return A field's name as a person would say it: `action` for `…/data[@name='action']/@value`.
    static String display(final String field) {
        final Matcher matcher = NAMED_FIELD.matcher(field);
        return matcher.matches()
                ? matcher.group(1)
                : field;
    }

    /// One record of the sample that became events.
    ///
    /// @param record The record, as the candidate was given it.
    /// @param fields Its fields.
    /// @param events Its events' leaves.
    private record Sampled(String record, Map<String, String> fields, Map<String, String> events) {

    }

    /// A categorical field and what it decides.
    ///
    /// @param field   The field's path.
    /// @param record  The record whose field is changed: one from the field's most common value.
    /// @param value   That record's value of the field.
    /// @param decided For each part of the events the field decides, what it holds for each of the field's
    ///                values.
    private record Decision(String field, Sampled record, String value, Map<String, Map<String, String>> decided) {

    }
}
