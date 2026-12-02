/*
 * Copyright 2016-2026 Crown Copyright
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
import stroom.learningflow.learning.StepRunner;
import stroom.learningflow.shared.RecordBoundary;
import stroom.learningflow.transformation.StreamFacts;

/// One step of a chain as the scorers see it: what went in, what came out, which element did it, and
/// whether that element is a parser. A parser's output records follow the input's structure, not the
/// target schema's, so the scorers that judge the meaning of events leave parser output alone.
///
/// @param boundary      What one record is where the input is XML or JSON (the record element, or the
///                      JSON array's items), so that yield counts the records the split step settled
///                      rather than the root's children; null where none was settled, in which case the
///                      root's children are the records.
/// @param configuration What the model wrote for this element (the stylesheet, or the parser's
///                      configuration), which the permitted check reads to see which functions it uses.
///                      Null where the step has none, e.g. while a chain is being chosen.
/// @param rerun         The candidate, ready to be run again over records a scorer chooses, or null where
///                      it cannot be (a served fragment, a parser, a run-only element). A scorer that needs
///                      it has nothing to measure without it.
public record Attempted(String elementType,
                        boolean parser,
                        String input,
                        StepResult result,
                        RecordBoundary boundary,
                        String configuration,
                        StreamFacts facts,
                        Rerun rerun) {

    public Attempted {
        facts = facts == null
                ? StreamFacts.none()
                : facts;
    }

    /// Creates a step that cannot be run again, as every step was before [Rerun] existed.
    ///
    /// @param elementType   The element's type.
    /// @param parser        Whether the element is a parser.
    /// @param input         What the step was given.
    /// @param result        What it produced.
    /// @param boundary      What one record is, or null.
    /// @param configuration What the model wrote for the element, or null.
    /// @param facts         Facts about the stream, or null.
    public Attempted(final String elementType,
                     final boolean parser,
                     final String input,
                     final StepResult result,
                     final RecordBoundary boundary,
                     final String configuration,
                     final StreamFacts facts) {
        this(elementType, parser, input, result, boundary, configuration, facts, null);
    }

    public Attempted(final String elementType,
                     final boolean parser,
                     final String input,
                     final StepResult result,
                     final RecordBoundary boundary,
                     final String configuration) {
        this(elementType, parser, input, result, boundary, configuration, StreamFacts.none());
    }

    public Attempted(final String elementType, final boolean parser, final String input, final StepResult result) {
        this(elementType, parser, input, result, null, null);
    }

    public static Attempted of(final StepRunner runner, final String input, final StepResult result) {
        return of(runner, input, result, null);
    }

    public static Attempted of(final StepRunner runner,
                               final String input,
                               final StepResult result,
                               final RecordBoundary boundary) {
        return of(runner, input, result, boundary, null);
    }

    public static Attempted of(final StepRunner runner,
                               final String input,
                               final StepResult result,
                               final RecordBoundary boundary,
                               final String configuration) {
        return of(runner, input, result, boundary, configuration, StreamFacts.none());
    }

    public static Attempted of(final StepRunner runner,
                               final String input,
                               final StepResult result,
                               final RecordBoundary boundary,
                               final String configuration,
                               final StreamFacts facts) {
        return new Attempted(runner.elementType(), runner.parser(), input, result, boundary, configuration,
                facts);
    }

    /// The same, for a step a scorer may run again.
    ///
    /// @param runner        The runner the step was run with.
    /// @param input         What the step was given.
    /// @param result        What it produced.
    /// @param boundary      What one record is, or null.
    /// @param configuration The candidate configuration.
    /// @param facts         Facts about the stream, or null.
    /// @param rerun         The candidate, ready to be run again, or null.
    /// @return The step as the scorers see it.
    public static Attempted of(final StepRunner runner,
                               final String input,
                               final StepResult result,
                               final RecordBoundary boundary,
                               final String configuration,
                               final StreamFacts facts,
                               final Rerun rerun) {
        return new Attempted(runner.elementType(), runner.parser(), input, result, boundary, configuration,
                facts, rerun);
    }
}
