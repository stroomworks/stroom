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

package stroom.learningflow.learning;

import stroom.learningflow.shared.LearnedUnknown;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/// What a walk of the flow settled, so that a later round of the same session, over the same sample, can
/// start where its work lies rather than at the first step.
///
/// A round after the first is about records of the stream the sample did not hold. Walking the flow again
/// from the start asked the model again for the chain, the split and the parser it had already given, each
/// with the sample, and the model could rewrite a parser that was right: in LF18L one session spent six of
/// its seventeen questions getting back to where its first round had been, and ran out of time. A round
/// started from what was settled is asked only for the transform, or, where the parser is at fault, for the
/// parser and what follows it, the flow's own rules deciding what comes after.
///
/// Everything here follows from the sample and the answers, so a resumed session that replays the same
/// answers settles the same, and starts its later rounds in the same place.
///
/// @param chain       The chain's element types, in order.
/// @param kind        What kind of input the chain's first element takes.
/// @param split       What one record is, where a split was settled; null otherwise.
/// @param records     The sample's records as the split cut them; null where no split was settled.
/// @param targets     The target event agreed for each kind of record; empty where none were asked for.
/// @param learned     What each element of the chain learned, in chain order.
/// @param previous    The configuration each element was last given, as the model wrote it, in chain order;
///                    null for one the exhaustion step wrote.
/// @param parserAt    The index of the flow step that last configured the parser, or -1 where the chain has
///                    none.
/// @param transformAt The index of the flow step that last configured the transform, other than the
///                    exhaustion step.
/// @param reopen      Whether the next round starts at the parser's step rather than the transform's.
public record Settled(List<String> chain,
                      InputKind kind,
                      Boundary split,
                      List<String> records,
                      List<Target> targets,
                      List<LearnedStep> learned,
                      List<String> previous,
                      int parserAt,
                      int transformAt,
                      boolean reopen) {

    /// Builds what a walk settled, where a later round can start from it.
    ///
    /// @return What was settled, or null where no transform step was walked, so a later round has nowhere
    ///         to start but the first step.
    static Settled of(final List<String> chain,
                      final InputKind kind,
                      final Boundary split,
                      final List<String> records,
                      final List<Target> targets,
                      final LearnedStep[] learned,
                      final String[] previous,
                      final int parserAt,
                      final int transformAt) {
        if (transformAt < 0) {
            return null;
        }
        // An element with a fixed configuration was given none by the model, so `previous` may hold nulls. A
        // configuration the exhaustion step wrote holds marked Unknowns, which every other question refuses,
        // so it is not shown as one to improve on
        final String[] shown = previous.clone();
        for (int i = 0; i < shown.length; i++) {
            if (shown[i] != null && shown[i].contains(LearnedUnknown.MARKER)) {
                shown[i] = null;
            }
        }
        return new Settled(List.copyOf(chain), kind, split, records == null
                ? null
                : List.copyOf(records), List.copyOf(targets),
                Collections.unmodifiableList(Arrays.asList(learned.clone())),
                Collections.unmodifiableList(Arrays.asList(shown)), parserAt, transformAt, false);
    }

    /// Returns this, to start the next round at the parser's step: the parser is asked again, shown the
    /// configuration it had, and every step after it is walked as the flow says.
    ///
    /// @return What was settled, reopened at the parser. Where the chain has no parser, it starts at the
    ///         transform.
    public Settled reopeningTheParser() {
        return new Settled(chain, kind, split, records, targets, learned, previous, parserAt, transformAt,
                parserAt >= 0);
    }

    /// @return The index of the flow step the next round starts at.
    int entry() {
        return reopen
                ? parserAt
                : transformAt;
    }
}
