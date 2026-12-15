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
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import net.sf.saxon.s9api.XdmNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/// The outcomes scorer: each record that says its action failed must become an event that says `Success` is
/// false. Event-logging takes an event with no `Success` to be a success, so a translation that puts the
/// failure only in a `Description`, or writes no `Outcome` at all, turns every failure into a success. That was
/// the commonest serious fault of runs LF12-11-A, B and C, in at least 16 of 98 drafts that scored 1.0 on every
/// other check.
///
/// Which records state a failure is read from the records themselves ([StatedFailures]). Each is judged on its
/// own events: the candidate is run again over that record alone ([Attempted#rerun]), so that one event that
/// says `Success` is false cannot stand for every failure in the stream. Where the candidate cannot be run
/// again, or was given a single record, the step's own output is judged as one.
///
/// It scores the share of the records that state a failure and became events whose events say so. A record
/// that became no event, a declared skip or a marked Unknown is not judged here: completeness and gaps report
/// those. It measures nothing where no record states a failure, for a parser, or where the target is not
/// event-logging.
public final class OutcomesScorer implements Scorer {

    private static final ElementId OUTCOMES = new ElementId("Outcomes");
    /// The most records of the sample that are run again, so that the check costs a bounded number of runs.
    private static final int MOST_RECORDS = 200;
    /// The most records a finding names; the rest are counted.
    private static final int MOST_NAMED = 5;
    /// An event that says its action failed.
    private static final String SAYS_FAILED = "descendant::*[local-name() = 'Outcome']"
                                              + "/*[local-name() = 'Success'][normalize-space(lower-case(.)) "
                                              + "= 'false']";

    @Override
    public Check type() {
        return Check.OUTCOMES;
    }

    @Override
    public Optional<Score> score(final ScorerParameters parameters,
                                 final Attempted step,
                                 final TargetSchema target) {
        if (step.parser() || !TargetSchema.isEventLoggingOrNone(target)) {
            return Optional.empty();
        }
        final Rerun rerun = step.rerun();
        if (rerun != null && rerun.records().size() > 1) {
            return byRecord(rerun);
        }
        return whole(step);
    }

    // Runs the candidate again over each record that states a failure, and judges that record's events alone
    private Optional<Score> byRecord(final Rerun rerun) {
        final List<String> records = rerun.records().subList(0, Math.min(MOST_RECORDS, rerun.records().size()));
        final List<Failure> failures = new ArrayList<>();
        for (int i = 0; i < records.size(); i++) {
            final Optional<String> stated = StatedFailures.in(GapsScorer.named(Leaves.fields(records.get(i))));
            if (stated.isPresent()) {
                failures.add(new Failure(i + 1, stated.get()));
            }
        }
        if (failures.isEmpty()) {
            return Optional.empty();
        }
        final List<Failure> wrong = new ArrayList<>();
        int judged = 0;
        // One session for the whole pass: on a node each compile builds a pipeline
        try (Rerun.Session session = rerun.open()) {
            for (final Failure failure : failures) {
                final StepResult result = session.run(records.get(failure.record() - 1));
                final Optional<Boolean> saysFailed = result.passed()
                        ? saysFailed(result.output())
                        : Optional.empty();
                if (saysFailed.isPresent()) {
                    judged++;
                    if (!saysFailed.get()) {
                        wrong.add(failure);
                    }
                }
            }
        }
        return scored(judged, wrong);
    }

    // Judges the step's output as one record: where the input states a failure, some event must say so
    private Optional<Score> whole(final Attempted step) {
        final Optional<OutputRecords> input = OutputRecords.parse(step.input());
        if (input.isEmpty()) {
            return Optional.empty();
        }
        final List<XdmNode> records = step.boundary() == null
                ? input.get().records()
                : input.get().recordsBy(step.boundary());
        final List<Failure> failures = new ArrayList<>();
        for (int i = 0; i < Math.min(MOST_RECORDS, records.size()); i++) {
            final Optional<String> stated = StatedFailures.in(
                    GapsScorer.named(Leaves.fields(records.get(i).toString())));
            if (stated.isPresent()) {
                // A step given one record, such as a held record judged on its own, names it as the record:
                // its number here is not its number in the stream
                failures.add(new Failure(records.size() == 1
                        ? 0
                        : i + 1, stated.get()));
            }
        }
        if (failures.isEmpty()) {
            return Optional.empty();
        }
        final Optional<Boolean> saysFailed = saysFailed(step.result().output());
        if (saysFailed.isEmpty()) {
            return Optional.empty();
        }
        return scored(failures.size(), saysFailed.get()
                ? List.of()
                : failures);
    }

    /// Whether the events of an output say their action failed: empty where the output holds no event to judge
    /// (it does not parse, or holds only declared skips and marked Unknowns).
    private static Optional<Boolean> saysFailed(final String output) {
        final Optional<OutputRecords> parsed = OutputRecords.parse(output);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        final List<XdmNode> events = parsed.get().records().stream()
                .filter(event -> !Admission.admits(parsed.get(), event))
                .toList();
        if (events.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(events.stream().anyMatch(event -> parsed.get().holds(event, SAYS_FAILED)));
    }

    private Optional<Score> scored(final int judged, final List<Failure> wrong) {
        if (judged == 0) {
            return Optional.empty();
        }
        final List<StoredError> findings = new ArrayList<>();
        if (!wrong.isEmpty()) {
            findings.add(new StoredError(Severity.WARNING, null, OUTCOMES, wrong.size() + " of " + judged
                    + (judged == 1
                    ? " record that says its action failed is"
                    : " records that say their action failed are")
                    + " written as a success. Where a record says the action failed, its event's Outcome must "
                    + "hold <Success>false</Success>: an event with no Success, or with the failure only in a "
                    + "Description, says the action succeeded."));
            for (int i = 0; i < Math.min(MOST_NAMED, wrong.size()); i++) {
                final Failure failure = wrong.get(i);
                final String record = failure.record() == 0
                        ? "The record"
                        : "Record " + failure.record();
                findings.add(new StoredError(Severity.WARNING, null, OUTCOMES, record + " says it failed ("
                        + failure.because() + "), but no event made of it says Success is false."));
            }
            if (wrong.size() > MOST_NAMED) {
                findings.add(new StoredError(Severity.WARNING, null, OUTCOMES, (wrong.size() - MOST_NAMED)
                        + " more records are written as successes."));
            }
        }
        return Optional.of(new Score(type(), (double) (judged - wrong.size()) / judged, findings));
    }


    // --------------------------------------------------------------------------------


    /// A record that states a failure.
    ///
    /// @param record  Its number in the sample, from 1, or 0 where the step was given it alone.
    /// @param because What says so, e.g. `status is "403"`.
    private record Failure(int record, String because) {

    }
}
