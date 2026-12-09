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

package stroom.learningflow.stage;

import stroom.learningflow.extraction.RecordJoin;
import stroom.learningflow.extraction.RecordSplit;
import stroom.learningflow.fragment.FragmentCodes;
import stroom.learningflow.fragment.FragmentCodes.ChainElement;
import stroom.learningflow.fragment.PipelineRuns;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.StepRunner;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.OutputRecords;
import stroom.learningflow.scoring.Scorecard;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.RecordBoundary;
import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.learningflow.stage.RegressionSet.Kind;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;
import stroom.util.shared.TextRange;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/// Replays a translation over a stream one record at a time, for a person reviewing it: each record as it
/// arrived beside what the translation made of it.
///
/// The translation is replayed with the module's step runners, the way the regression corpus judges a record
/// (see [Corpus]): the parser splits the stream into records, and the rest of the chain is run over each
/// record alone, as the fragment's `SplitFilter` gives it them. That pairs every record with exactly its own
/// output, however many events (or none) it became, which reading the output of a whole run could not.
///
/// Each record's output is judged by the record bar, the Learning Flow's checks that judge records one at a
/// time, as a served record is. Nothing is recorded.
final class RecordReviews {

    /// The element type a record's output is judged as, as when a stream is served.
    private static final String TRANSFORM = XsltStep.ELEMENT_TYPE;

    private final Map<String, StepRunner> runners;
    private final FragmentCodes codes;
    private final Judging judging;

    /// @param runners Runners for the element types a fragment may hold.
    /// @param codes   Reads a fragment's chain and the code each element runs with.
    /// @param judging Builds the bar a record is held to.
    RecordReviews(final List<StepRunner> runners, final FragmentCodes codes, final Judging judging) {
        this.runners = runners.stream()
                .collect(Collectors.toMap(StepRunner::elementType, Function.identity(), (first, second) -> first));
        this.codes = codes;
        this.judging = judging;
    }

    /// Replays a translation over the text of a stream that is held in memory: the whole stream, or its start
    /// where it is longer (see [Input#PREFIX_BYTES]). Where only the start is held, the last record read may
    /// have been cut short, so it is left out.
    ///
    /// @param doc         The Learning Flow the translation is judged under.
    /// @param binding     The translation.
    /// @param input       The stream.
    /// @param learnedFrom Whether the translation was learned from this stream, in which case each record says
    ///                    whether the AI was shown it.
    /// @return Every record read, with what the translation made of it; or why none can be shown.
    Replay replay(final LearningFlowDoc doc,
                  final Binding binding,
                  final Input input,
                  final boolean learnedFrom) {
        final List<ChainElement> chain = codes.chain(binding.getPipeline());
        if (chain.isEmpty()) {
            return Replay.refused("The translation's pipeline has been deleted, or holds no elements.");
        }
        final List<Step> steps = new ArrayList<>();
        for (final ChainElement element : chain) {
            if (PipelineRuns.SPLIT_FILTER.equals(element.type())) {
                // It only divides the stream into records, which the replay does itself
                continue;
            }
            final StepRunner runner = runners.get(element.type());
            if (runner == null) {
                return Replay.refused("The translation holds a " + element.type() + " element, which can't be "
                                      + "replayed record by record.");
            }
            steps.add(new Step(runner, element.code()));
        }
        final RecordBoundary boundary = binding.getRecordBoundary();
        final int depth = boundary == null
                ? 1
                : boundary.splitDepth().orElse(1);
        final Split split = split(steps, input.data(), depth);
        if (split.refusal() != null) {
            return Replay.refused(split.refusal());
        }
        final List<String> records = input.complete() || split.records().isEmpty()
                ? split.records()
                : split.records().subList(0, split.records().size() - 1);
        if (records.isEmpty()) {
            return Replay.refused(input.complete()
                    ? "The translation found no records in this stream."
                    : "This stream is too long to show and its start holds no whole record: it may be a single "
                      + "XML or JSON document, which can't be read in part.");
        }
        final int seen = learnedFrom
                ? seenByAi(steps, LearningPrefix.learningPrefix(input.data(), doc), depth)
                : -1;
        final List<Step> transforms = steps.stream()
                .dropWhile(step -> step.runner().parser())
                .toList();
        final Scorecard bar = judging.recordBar(doc);
        final List<Replayed> replayed = new ArrayList<>();
        final List<StepRunner.Prepared> prepared = new ArrayList<>();
        try {
            // Compile once and run once per record; compiling per record would compile a stylesheet ten
            // thousand times for a stream of ten thousand records
            for (final Step transform : transforms) {
                prepared.add(transform.runner().prepare(transform.configuration()));
            }
            for (int i = 0; i < records.size(); i++) {
                final String record = records.get(i);
                final StepResult result = transformed(prepared, record);
                replayed.add(new Replayed(i + 1,
                        record,
                        text(input.data(), split.spans(), records.size(), i),
                        result.output(),
                        result.diagnostics(),
                        judged(bar, result, boundary),
                        seen < 0
                                ? null
                                : i < seen));
            }
        } finally {
            prepared.forEach(StepRunner.Prepared::close);
        }
        return new Replay(List.copyOf(replayed), input.complete(), null);
    }

    /// Describes a replayed record for the person reviewing it.
    ///
    /// @param replayed The record.
    /// @return It as the review shows it.
    static ReviewedRecord reviewed(final Replayed replayed) {
        final Optional<OutputRecords> parsed = OutputRecords.parse(replayed.output());
        final int events = parsed.map(output -> output.records().size()).orElse(0);
        final List<String> skipReasons = parsed.map(OutputRecords::skipReasons).orElse(List.of());
        final boolean skipped = parsed.map(output -> !output.skips().isEmpty()).orElse(false);
        final RecordOutcome outcome;
        if (events == 0) {
            outcome = skipped
                    ? RecordOutcome.SKIPPED
                    : RecordOutcome.NOTHING;
        } else if (Corpus.kindOf(replayed.output()) == Kind.UNKNOWN) {
            outcome = RecordOutcome.UNKNOWN;
        } else {
            outcome = events == 1
                    ? RecordOutcome.EVENT
                    : RecordOutcome.EVENTS;
        }
        final String problem = replayed.diagnostics().stream()
                .filter(error -> error.getSeverity() != null
                                 && error.getSeverity().greaterThanOrEqual(Severity.ERROR))
                .map(StoredError::getMessage)
                .findFirst()
                .orElse(null);
        return new ReviewedRecord(replayed.number(),
                replayed.text() == null
                        ? replayed.record()
                        : replayed.text(),
                replayed.text() != null,
                replayed.output(),
                outcome,
                events,
                skipReasons.isEmpty()
                        ? null
                        : skipReasons.get(0),
                problem,
                replayed.verdict() == null
                        ? List.of()
                        : replayed.verdict().judgements().stream()
                                .filter(judgement -> !judgement.metThreshold())
                                .map(Judgement::setting)
                                .map(setting -> setting.getCheck().getDisplayValue())
                                .toList(),
                replayed.seenByAi());
    }

    // Splits the stream into records with the chain's parser, or, where the chain has none (its input is
    // already XML), at the record depth; and, where the parser reports where each record began and ended,
    // keeps those spans so that each record's raw text can be shown
    private static Split split(final List<Step> steps, final String text, final int depth) {
        if (steps.isEmpty() || !steps.get(0).runner().parser()) {
            return new Split(RecordSplit.split(text, depth), List.of(), null);
        }
        final Step parser = steps.get(0);
        final StepResult parsed = parser.runner().run(parser.configuration(), text);
        if (parsed.output() == null) {
            return new Split(List.of(), List.of(), "The translation's parser made nothing of this stream"
                                                   + parsed.diagnostics().stream()
                                                           .map(StoredError::getMessage)
                                                           .findFirst()
                                                           .map(message -> ": " + message)
                                                           .orElse("."));
        }
        final List<TextRange> spans = parsed.recordRanges() == null
                ? List.of()
                : parsed.recordRanges();
        return new Split(RecordSplit.split(parsed.output(), depth), spans, null);
    }

    // How many records the AI was shown: those of the part of the stream it learned from
    private static int seenByAi(final List<Step> steps, final String prefix, final int depth) {
        return split(steps, prefix, depth).records().size();
    }

    // Runs a record through the chain after its parser. The first element is given the record; each element
    // after it is given what the one before wrote, one written record at a time, as a fragment runs it
    private static StepResult transformed(final List<StepRunner.Prepared> prepared, final String record) {
        String current = record;
        final List<StoredError> diagnostics = new ArrayList<>();
        for (int i = 0; i < prepared.size() && current != null; i++) {
            final StepRunner.Prepared step = prepared.get(i);
            if (i == 0) {
                final StepResult result = step.run(current);
                diagnostics.addAll(result.diagnostics());
                current = result.output();
            } else {
                final List<String> written = RecordSplit.split(current, 1);
                final List<String> outputs = new ArrayList<>();
                for (final String piece : written.isEmpty()
                        ? List.of(current)
                        : written) {
                    final StepResult result = step.run(piece);
                    diagnostics.addAll(result.diagnostics());
                    if (result.output() != null) {
                        outputs.add(result.output());
                    }
                }
                current = RecordJoin.join(outputs);
            }
        }
        return new StepResult(current, List.copyOf(diagnostics));
    }

    // The record's raw text, where the parser said where every record lay; null otherwise
    private static String text(final String data, final List<TextRange> spans, final int records, final int index) {
        if (spans.size() < records || index >= spans.size()) {
            return null;
        }
        return Inputs.cut(data, spans.get(index)).orElse(null);
    }

    // Judges a record's output by the record bar, as a served record is judged; null where it wrote nothing,
    // which serving never judges either
    private static Verdict judged(final Scorecard bar, final StepResult result, final RecordBoundary boundary) {
        if (result.output() == null) {
            return null;
        }
        return bar.judge(new Attempted(TRANSFORM, false, null, new StepResult(result.output(), List.of()),
                boundary, null));
    }


    // --------------------------------------------------------------------------------


    /// What a replay found.
    ///
    /// @param records  Every record read, in stream order.
    /// @param complete Whether the records are the whole stream, rather than its start.
    /// @param refusal  Why no records can be shown, where they can't; otherwise null.
    record Replay(List<Replayed> records, boolean complete, String refusal) {

        static Replay refused(final String refusal) {
            return new Replay(List.of(), true, refusal);
        }
    }

    /// One record of a replay.
    ///
    /// @param number      Where it sits in the stream, counting from 1.
    /// @param record      The record as the parser split it: the single-record document the transform is
    ///                    given.
    /// @param text        Its raw text, where the parser said where it lay; otherwise null.
    /// @param output      What the translation wrote for it; null for nothing.
    /// @param diagnostics What the translation reported while writing it.
    /// @param verdict     The record bar's verdict on the output; null where there was no output.
    /// @param seenByAi    Whether the AI was shown it; null where that isn't known.
    record Replayed(int number,
                    String record,
                    String text,
                    String output,
                    List<StoredError> diagnostics,
                    Verdict verdict,
                    Boolean seenByAi) {

    }

    // One element of the chain, with the code it runs
    private record Step(StepRunner runner, String configuration) {

    }

    // A stream split into records, with each record's span where the parser reported it
    private record Split(List<String> records, List<TextRange> spans, String refusal) {

    }
}
