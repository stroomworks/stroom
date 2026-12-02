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
import stroom.learningflow.learning.StepRunner;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// A candidate that a scorer may run again, over records of its own choosing, exactly as the step ran it:
/// the same runner and the same configuration, one record at a time.
///
/// Most scorers judge the output the step already produced. A scorer that asks what the candidate does with
/// input it was *not* given (such as [MarkerScorer], which changes one value of a record and looks at the
/// event that comes out) needs to run it again, and this is how it does so without knowing which runner or
/// which pipeline the step used.
public final class Rerun {

    private final StepRunner runner;
    private final String configuration;
    private final List<String> records;

    private Rerun(final StepRunner runner, final String configuration, final List<String> records) {
        this.runner = Objects.requireNonNull(runner);
        this.configuration = Objects.requireNonNull(configuration);
        this.records = List.copyOf(records);
    }

    /// Creates a rerun of a configured step.
    ///
    /// @param runner        The runner the step was run with.
    /// @param configuration The candidate configuration the step was run with.
    /// @param records       The records the step was given, one XML document each, as the fragment's
    ///                      `SplitFilter` gives them. A step that was run over its whole input at once has
    ///                      that input as its one record.
    /// @return The rerun.
    public static Rerun of(final StepRunner runner, final String configuration, final List<String> records) {
        return new Rerun(runner, configuration, records);
    }

    /// @return The records the step was given, one XML document each, in order.
    public List<String> records() {
        return records;
    }

    /// Opens a session that runs the candidate many times over, compiling it once. On a node each compile
    /// builds a pipeline, so a scorer that runs the candidate once per field it changes opens one session
    /// for the whole of its pass.
    ///
    /// @return The session, which the caller must close.
    public Session open() {
        return new Session(runner.prepare(configuration));
    }

    /// Runs the candidate over each of the given records, compiling it once.
    ///
    /// @param inputs The records to run it over, one XML document each.
    /// @return One result per record, in the same order.
    public List<StepResult> run(final List<String> inputs) {
        final List<StepResult> results = new ArrayList<>(inputs.size());
        try (StepRunner.Prepared prepared = runner.prepare(configuration)) {
            for (final String input : inputs) {
                results.add(prepared.run(input));
            }
        }
        return results;
    }


    // --------------------------------------------------------------------------------


    /// The candidate, compiled once and run as often as a scorer needs.
    public static final class Session implements AutoCloseable {

        private final StepRunner.Prepared prepared;

        private Session(final StepRunner.Prepared prepared) {
            this.prepared = prepared;
        }

        /// Runs the candidate over one record.
        ///
        /// @param input The record, as one XML document.
        /// @return What the candidate made of it.
        public StepResult run(final String input) {
            return prepared.run(input);
        }

        @Override
        public void close() {
            prepared.close();
        }
    }
}
