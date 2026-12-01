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

import stroom.learningflow.fragment.InputRead;
import stroom.learningflow.fragment.ServedStream;
import stroom.learningflow.fragment.Shortfalls;
import stroom.learningflow.fragment.StoppedRun;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the worker's full pass over a held stream when the binding stops partway on a fatal error, as a
/// learned stylesheet does on a record that matches two of its template rules at the same priority.
///
/// Before this, such a pass counted as clear: the worker woke the stream, serving deferred it again, and a
/// new session opened on every promotion, which the per-stream session limit did not stop because each
/// promotion changes the stamp it counts against.
class TestHeldPass {

    private static final StoredError TIE = new StoredError(Severity.FATAL_ERROR, null, new ElementId("xsltFilter"),
            "XTDE0540: Ambiguous rule match for /map/map[1]");
    private static final String RECORD = "<map><map><string key=\"kind\">login</string></map></map>";

    @Test
    void aPassThatStoppedIsNotClear() {
        final HeldPass pass = new HeldPass(nothingShort(), stopped(), null);

        assertThat(pass.clear()).isFalse();
    }

    @Test
    void aPassThatStoppedIsJudgedOnTheRecordItStoppedOn() {
        final Judged judged = new HeldPass(nothingShort(), stopped(), null).judged();

        assertThat(judged.score()).isZero();
        assertThat(judged.held())
                .describedAs("the next question's candidates are held to the record that met the tie")
                .containsExactly(RECORD);
        assertThat(judged.fellShort()).isEqualTo(Set.of(2));
        assertThat(judged.diagnostics().getFirst().getMessage())
                .contains("stopped on record 3")
                .contains("XTDE0540")
                .contains(RECORD);
        assertThat(judged.diagnostics()).contains(TIE);
    }

    @Test
    void theReasonIsTheError() {
        assertThat(new HeldPass(nothingShort(), stopped(), null).reason(2))
                .startsWith("The translation stopped on record 3 with a fatal error: XTDE0540")
                .endsWith("on the held stream, round 2");
    }

    @Test
    void aPassThatNeitherStoppedNorFellShortNorLostInputIsClear() {
        final ServedStream served = new ServedStream(3, 1.0, List.of(), Optional.empty(), 0, List.of(),
                new InputRead(3, 0, 30L));

        assertThat(new HeldPass(nothingShort(), served, null).clear()).isTrue();
    }

    @Test
    void aStopWithNoRecordToShowIsStillJudged() {
        // A fragment with no parser of its own cannot say which record it stopped on
        final ServedStream served = new ServedStream(0, 0.0, List.of(TIE), Optional.empty(), 0, List.of(),
                InputRead.UNKNOWN, Optional.of(new StoppedRun(TIE, -1, null)));

        final Judged judged = new HeldPass(nothingShort(), served, null).judged();

        assertThat(judged.held()).isEmpty();
        assertThat(judged.fellShort()).isEmpty();
        assertThat(judged.diagnostics().getFirst().getMessage())
                .isEqualTo("The translation stopped with a fatal error: " + TIE.getMessage());
    }

    private static Shortfalls nothingShort() {
        // No record is judged, so none falls short
        return new Shortfalls((index, record, parsed) -> {
            throw new AssertionError("not judged");
        }, 5);
    }

    private static ServedStream stopped() {
        return new ServedStream(2, 1.0, List.of(TIE), Optional.empty(), 0, List.of(), new InputRead(2, 0, 50L),
                Optional.of(new StoppedRun(TIE, 2, RECORD)));
    }
}
