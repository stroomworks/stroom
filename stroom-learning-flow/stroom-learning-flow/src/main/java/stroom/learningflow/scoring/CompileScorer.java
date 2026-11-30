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

import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.ScorerParameters;
import stroom.learningflow.transformation.TemplateTies;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/// The compile check as a scorer. A step that produced output scores one. A step that could not run (e.g.
/// refused by the Data Splitter schema or rejected by Saxon) scores zero, and its diagnostics are the
/// feedback, which is the most useful feedback the model can receive.
///
/// A step also scores zero where:
///
/// - it logged a `FATAL_ERROR`, even though some records wrote output. A stylesheet run record by record
///   that stops on some records (for example on a record matching two template rules of the same
///   priority, see [TemplateTies]) still writes the others, and would otherwise pass here and be refused,
///   if at all, by the completeness check under the wrong name;
/// - it is a stylesheet in which [TemplateTies#ambiguities] finds a tie, or something that would hide one.
///   That needs the stylesheet, which only the conversation's own judging gives the step; every learning,
///   relearning and improvement goes through it, and the error that [TemplateTies#strict] makes Saxon
///   raise covers the other paths.
///
/// Ties are judged here rather than by the safety check (`LearnedStylesheetCheck`, behind the permitted
/// check), deliberately: a tie is a fault to be fixed, and a refusal from the safety check would give the
/// learner up as unsafe.
public final class CompileScorer implements Scorer {

    private static final ElementId COMPILE = new ElementId("Compile");

    @Override
    public Check type() {
        return Check.COMPILE;
    }

    @Override
    public Optional<Score> score(final ScorerParameters parameters,
                                 final Attempted step,
                                 final TargetSchema target) {
        final List<StoredError> diagnostics = new ArrayList<>(step.result().diagnostics());
        boolean failed = step.result().output() == null
                         || diagnostics.stream().anyMatch(error -> error.getSeverity() == Severity.FATAL_ERROR);
        if (step.configuration() != null && XsltStep.ELEMENT_TYPE.equals(step.elementType())) {
            for (final String fault : TemplateTies.ambiguities(step.configuration())) {
                diagnostics.add(new StoredError(Severity.ERROR, null, COMPILE, fault));
                failed = true;
            }
        }
        return Optional.of(new Score(type(), failed
                ? 0.0
                : 1.0, diagnostics));
    }
}
