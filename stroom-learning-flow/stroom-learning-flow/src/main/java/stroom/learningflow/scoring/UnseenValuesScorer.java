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
import stroom.learningflow.mapping.EmbeddedMapping;
import stroom.learningflow.mapping.Mapping;
import stroom.learningflow.mapping.Mapping.Table;
import stroom.learningflow.mapping.MappingProbe;
import stroom.learningflow.mapping.MappingReader;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.ScorerParameters;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import net.sf.saxon.s9api.XdmNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/// The declared unseen-value scorer, which holds a translation learned as a mapping to what its own tables
/// say about a value the sample did not hold.
///
/// Every table of a mapping states what a value no row matches becomes: the record is skipped, or the
/// table gives a stated value. This checks that the stylesheet the mapping compiled to does exactly that.
/// For each field of a record, it sets the field to [MarkerScorer#MARKER] and works out, without running the
/// stylesheet, what changes:
///
/// - a field the record's kind depends on is left alone, because what becomes of a record no kind matches is
///   the mapping's `unmatched` rule, not a table's;
/// - otherwise the tables that now read a value no row can match, and that the record's event uses, are
///   *reached*. A table another kind uses is not reached by this record.
///
/// It then runs the stylesheet and judges the reached tables together, since one record has one outcome:
///
/// - **where any reached table skips**, the record must be declared skipped: one event fewer and one skip
///   more than the same document made unchanged;
/// - **where every reached table gives a stated value**, the number of events must be unchanged and each
///   stated value must be in them.
///
/// What came out is compared with what the same document made unchanged, because the transform may be given
/// a whole document of records at once rather than one at a time. A table is counted as tested only once it
/// has been judged so; one that no field of the sample reaches (one that reads a constant, say) is not.
/// Where the stylesheet has been edited by hand since it was compiled, its mapping no longer describes it,
/// and that is reported as a failure, since nothing it declares can be relied on.
///
/// It measures nothing for a translation learned as XSLT, which holds no mapping; [MarkerScorer] judges
/// those by experiment alone.
public final class UnseenValuesScorer implements Scorer {

    private static final ElementId UNSEEN = new ElementId("Unseen");
    /// The most records of the sample tried, so that the check costs a bounded number of runs.
    private static final int MOST_RECORDS = 30;

    @Override
    public Check type() {
        return Check.UNSEEN;
    }

    @Override
    public Optional<Score> score(final ScorerParameters parameters,
                                 final Attempted step,
                                 final TargetSchema target) {
        final Rerun rerun = step.rerun();
        if (rerun == null || step.parser() || !XsltStep.ELEMENT_TYPE.equals(step.elementType())) {
            return Optional.empty();
        }
        final Optional<String> json = EmbeddedMapping.json(step.configuration());
        if (json.isEmpty()) {
            return Optional.empty();
        }
        if (EmbeddedMapping.editedByHand(step.configuration())) {
            return Optional.of(new Score(type(), 0.0, List.of(warning("The stylesheet has been changed since it "
                    + "was compiled from its mapping, so what the mapping declares for unseen values no longer "
                    + "describes it. Remove its lfm:mapping element if the change was meant."))));
        }
        final MappingReader.Read read = MappingReader.read(json.get());
        if (!read.isMapping() || read.mapping().tables().isEmpty()) {
            return Optional.empty();
        }
        final Mapping mapping = read.mapping();
        final MappingProbe probe = new MappingProbe(mapping);
        final Map<String, Boolean> judged = new LinkedHashMap<>();
        final List<StoredError> failures = new ArrayList<>();
        final List<String> records = rerun.records().subList(0, Math.min(MOST_RECORDS, rerun.records().size()));
        try (Rerun.Session session = rerun.open()) {
            for (final String record : records) {
                if (judged.size() == mapping.tables().size()) {
                    break;
                }
                final List<Context> contexts = contexts(probe, record);
                if (contexts.isEmpty()) {
                    continue;
                }
                final Counted before = counted(session.run(record));
                for (final String field : Leaves.fields(record).keySet()) {
                    final Optional<String> changed = Leaves.withField(record, field, MarkerScorer.MARKER);
                    if (changed.isEmpty()) {
                        continue;
                    }
                    final Optional<List<String>> reached = reached(contexts, contexts(probe, changed.get()));
                    // Every table reached decides what to expect, but one already judged is not judged again
                    if (reached.isPresent() && !judged.keySet().containsAll(reached.get())) {
                        final List<String> tables = reached.get();
                        final Counted after = counted(session.run(changed.get()));
                        judge(mapping, tables, field, before, after, judged, failures);
                    }
                }
            }
        }
        if (judged.isEmpty()) {
            return Optional.empty();
        }
        final long passed = judged.values().stream().filter(Boolean::booleanValue).count();
        return Optional.of(new Score(type(), (double) passed / judged.size(), failures));
    }

    /// Reads what each record of a document holds: the value each table reads, its kind, and the tables its
    /// event uses. A document is usually one record, but the transform may be given many at once.
    ///
    /// @return One context per record, in order; empty where the document holds none the mapping can read,
    ///         or a record's kind cannot be worked out.
    private static List<Context> contexts(final MappingProbe probe, final String document) {
        final List<Context> contexts = new ArrayList<>();
        for (final XdmNode record : probe.records(document)) {
            final MappingProbe.Read read = probe.read(record);
            if (read.kind() == MappingProbe.Read.UNKNOWN) {
                return List.of();
            }
            contexts.add(new Context(read.inputs(), read.kind(), probe.tablesUsedBy(probe.eventOf(read.kind()))));
        }
        return contexts;
    }

    /// Works out which tables a changed field reaches: in the record that holds the marker, the tables its
    /// event uses that now read it.
    ///
    /// @param before  The records as they were.
    /// @param after   The records with the field changed.
    /// @return The tables reached, or empty where the change is not one a table decides: the records could
    ///         not be matched up, or the change gave a record another kind, which is the `unmatched` rule's
    ///         business, not a table's.
    private static Optional<List<String>> reached(final List<Context> before,
                                                  final List<Context> after) {
        if (before.size() != after.size()) {
            return Optional.empty();
        }
        final Set<String> reached = new LinkedHashSet<>();
        for (int i = 0; i < before.size(); i++) {
            if (before.get(i).kind() != after.get(i).kind()) {
                return Optional.empty();
            }
            final Set<String> used = before.get(i).used();
            after.get(i).inputs().forEach((name, value) -> {
                if (used.contains(name)
                    && value.toUpperCase(Locale.ROOT).contains(MarkerScorer.MARKER)) {
                    reached.add(name);
                }
            });
        }
        return Optional.of(List.copyOf(reached));
    }

    /// Judges what became of a record that reached some tables, all together.
    private static void judge(final Mapping mapping,
                              final List<String> reached,
                              final String field,
                              final Counted before,
                              final Counted after,
                              final Map<String, Boolean> judged,
                              final List<StoredError> failures) {
        final String given = "Given a value of " + MarkerScorer.display(field) + " the sample did not hold, ";
        final List<String> skipping = reached.stream()
                .filter(name -> mapping.tables().get(name).otherwise().skips())
                .toList();
        if (!skipping.isEmpty()) {
            // One skipping table is enough to skip the record, whatever the others would give, so only the
            // skipping tables are judged on it
            final boolean skipped = after.events() == before.events() - 1 && after.skips() == before.skips() + 1;
            final List<String> unjudged = skipping.stream().filter(name -> !judged.containsKey(name)).toList();
            if (unjudged.isEmpty()) {
                return;
            }
            unjudged.forEach(name -> judged.put(name, skipped));
            if (!skipped) {
                failures.add(warning(given + tables(unjudged) + " declare" + (unjudged.size() == 1
                        ? "s"
                        : "") + " the record skipped, but the translation wrote an event."));
            }
            return;
        }
        for (final String name : reached) {
            if (judged.containsKey(name)) {
                continue;
            }
            final Table table = mapping.tables().get(name);
            final String value = table.otherwise().value();
            final boolean kept = after.events() == before.events();
            final boolean held = kept && after.leaves().values().stream().anyMatch(leaf -> holds(leaf, value));
            judged.put(name, held);
            if (!held) {
                failures.add(warning(given + "table " + name + " declares the value \"" + value + "\", but "
                                     + (kept
                        ? "no part of the event holds it."
                        : "the translation wrote no event.")));
            }
        }
    }

    /// @return Whether a leaf, which may hold several events' values joined by " | ", holds a value.
    private static boolean holds(final String leaf, final String value) {
        for (final String part : leaf.split(" \\| ", -1)) {
            if (part.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static String tables(final List<String> names) {
        return names.size() == 1
                ? "table " + names.getFirst()
                : "tables " + String.join(", ", names);
    }

    /// @return How many events and declared skips a run made, and the leaves of its events.
    private static Counted counted(final StepResult result) {
        if (!result.passed()) {
            return new Counted(0, 0, Map.of());
        }
        final Optional<OutputRecords> records = OutputRecords.parse(result.output());
        return new Counted(records.map(found -> found.records().size()).orElse(0),
                records.map(found -> found.skips().size()).orElse(0),
                Leaves.events(result.output()).orElse(Map.of()));
    }

    private static StoredError warning(final String message) {
        return new StoredError(Severity.WARNING, null, UNSEEN, message);
    }

    /// What one run made.
    ///
    /// @param events The number of events.
    /// @param skips  The number of declared skips.
    /// @param leaves The leaves of the events.
    private record Counted(int events, int skips, Map<String, String> leaves) {

    }

    /// What a record holds, as far as the check needs.
    ///
    /// @param inputs The value each table reads.
    /// @param kind   The record's kind, as [MappingProbe.Read#kind] gives it.
    /// @param used   The tables the record's event uses.
    private record Context(Map<String, String> inputs, int kind, Set<String> used) {

    }
}
