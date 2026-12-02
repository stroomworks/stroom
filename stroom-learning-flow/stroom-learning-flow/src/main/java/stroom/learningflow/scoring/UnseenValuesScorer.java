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
import stroom.learningflow.mapping.MappingReader;
import stroom.learningflow.mapping.MappingValidator;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.ScorerParameters;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import java.util.ArrayList;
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
/// For each field of a record, it sets the field to [MarkerScorer#MARKER], works out which tables now read
/// a value no row can match, runs the stylesheet, and expects, for each such table:
///
/// - **`otherwise: skip`**: the record is declared skipped, and becomes no event;
/// - **`otherwise: value`**: an event that holds the stated value.
///
/// What came out is compared with what the same document made unchanged, because the transform may be given
/// a whole document of records at once rather than one at a time: a skip must take away exactly one event
/// and add one declared skip, and a stated value must leave the number of events as it was.
///
/// A table whose value no field of the sample's records can reach (one that reads a constant, say) is not
/// tested. Where the stylesheet has been edited by hand since it was compiled, its mapping no longer
/// describes it, and that is reported as a failure, since nothing it declares can be relied on.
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
                    + "describes it."))));
        }
        final MappingReader.Read read = MappingReader.read(json.get());
        if (!read.isMapping() || read.mapping().tables().isEmpty()) {
            return Optional.empty();
        }
        final Mapping mapping = read.mapping();
        final Set<String> tested = new LinkedHashSet<>();
        final List<StoredError> failures = new ArrayList<>();
        final List<String> records = rerun.records().subList(0, Math.min(MOST_RECORDS, rerun.records().size()));
        for (final String record : records) {
            if (tested.size() == mapping.tables().size()) {
                break;
            }
            final Counted before = counted(rerun.run(List.of(record)).getFirst());
            for (final String field : Leaves.fields(record).keySet()) {
                final Optional<String> changed = Leaves.withField(record, field, MarkerScorer.MARKER);
                if (changed.isEmpty()) {
                    continue;
                }
                final List<String> reached = reached(mapping, changed.get(), tested);
                if (reached.isEmpty()) {
                    continue;
                }
                final Counted after = counted(rerun.run(List.of(changed.get())).getFirst());
                for (final String name : reached) {
                    tested.add(name);
                    final Table table = mapping.tables().get(name);
                    judge(name, table, field, before, after).ifPresent(failures::add);
                }
            }
        }
        if (tested.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Score(type(), (double) (tested.size() - failures.size()) / tested.size(),
                failures));
    }

    /// @return The tables not yet tested that now read a value holding the marker.
    private static List<String> reached(final Mapping mapping, final String record, final Set<String> tested) {
        final List<String> reached = new ArrayList<>();
        MappingValidator.tableInputs(mapping, record).ifPresent(inputs -> inputs.forEach((name, value) -> {
            if (!tested.contains(name) && value.toUpperCase(Locale.ROOT).contains(MarkerScorer.MARKER)) {
                reached.add(name);
            }
        }));
        return reached;
    }

    /// Judges what became of a record whose value no row of a table matches.
    ///
    /// @return What is wrong, or empty where the stylesheet did what the table declares.
    private static Optional<StoredError> judge(final String name,
                                               final Table table,
                                               final String field,
                                               final Counted before,
                                               final Counted after) {
        final String given = "Given a value of " + MarkerScorer.display(field) + " the sample did not hold, ";
        if (table.otherwise().skips()) {
            return after.events() == before.events() - 1 && after.skips() == before.skips() + 1
                    ? Optional.empty()
                    : Optional.of(warning(given + "table " + name + " declares the record skipped, but the "
                                          + "translation wrote an event."));
        }
        final String value = table.otherwise().value();
        if (after.events() != before.events()) {
            return Optional.of(warning(given + "table " + name + " declares the value \"" + value + "\", but the "
                                       + "translation wrote no event."));
        }
        return after.leaves().values().stream().anyMatch(held -> held.equals(value)
                                                                 || held.contains(" | " + value)
                                                                 || held.startsWith(value + " | "))
                ? Optional.empty()
                : Optional.of(warning(given + "table " + name + " declares the value \"" + value + "\", but no "
                                      + "part of the event holds it."));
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
}
