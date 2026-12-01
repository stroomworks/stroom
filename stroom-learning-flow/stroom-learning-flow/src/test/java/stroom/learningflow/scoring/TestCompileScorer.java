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
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the compile check, in particular that a stylesheet whose template rules tie, or that stopped on a
/// fatal error after writing some records, fails it under its own name rather than passing it and being
/// refused, if at all, by the completeness check (proposal A2 in `docs/learning-flow-translation-review.md`).
class TestCompileScorer {

    private static final String RECORDS_JSONL = """
            <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                xpath-default-namespace="http://www.w3.org/2005/xpath-functions">
              <xsl:template match="/map/map[string[@key='kind'] = 'login']"><Login/></xsl:template>
              <xsl:template match="/map/map"><Skipped/></xsl:template>
            </xsl:stylesheet>""";
    private static final String OUTPUT = "<Events><Event/></Events>";
    private static final XsltStep XSLT = new XsltStep();

    @Test
    void aStepThatWroteOutputCleanlyPasses() {
        assertThat(score(Attempted.of(XSLT, "<in/>", new StepResult(OUTPUT, List.of())))).isEqualTo(1.0);
    }

    @Test
    void aStepThatWroteNothingFails() {
        assertThat(score(Attempted.of(XSLT, "<in/>", new StepResult(null, List.of(fatal("will not compile"))))))
                .isZero();
    }

    @Test
    void aStepThatStoppedOnSomeRecordsFailsAlthoughItWroteOthers() {
        // Judging.rerun and Judging.judge go straight to the scorers, and a stylesheet run record by record
        // writes the records it did not stop on
        final StoredError stopped = fatal("XTDE0540: Ambiguous rule match for /map/map[1]");

        final Score score = new CompileScorer().score(null,
                Attempted.of(XSLT, "<in/>", new StepResult(OUTPUT, List.of(stopped))), null).orElseThrow();

        assertThat(score.value()).isZero();
        assertThat(score.diagnostics()).contains(stopped);
    }

    @Test
    void aWarningAloneDoesNotFailIt() {
        final StoredError warning = new StoredError(Severity.WARNING, null, new ElementId("xsltFilter"),
                "XTDE0540: Ambiguous rule match");

        assertThat(score(Attempted.of(XSLT, "<in/>", new StepResult(OUTPUT, List.of(warning))))).isEqualTo(1.0);
    }

    @Test
    void aStylesheetWhoseTemplatesTieFailsWithTheReason() {
        final Score score = new CompileScorer().score(null,
                Attempted.of(XSLT, "<in/>", new StepResult(OUTPUT, List.of()), null, RECORDS_JSONL), null)
                .orElseThrow();

        assertThat(score.value()).isZero();
        assertThat(score.diagnostics())
                .singleElement()
                .satisfies(error -> {
                    assertThat(error.getSeverity()).isEqualTo(Severity.ERROR);
                    assertThat(error.getMessage()).contains("'/map/map'").contains("priority=\"-1\"");
                });
    }

    @Test
    void theFixedStylesheetPasses() {
        final String fixed = RECORDS_JSONL.replace("match=\"/map/map\">", "match=\"/map/map\" priority=\"-1\">");

        assertThat(score(Attempted.of(XSLT, "<in/>", new StepResult(OUTPUT, List.of()), null, fixed)))
                .isEqualTo(1.0);
    }

    @Test
    void aStepWithoutItsStylesheetIsJudgedOnItsRunAlone() {
        // Only the conversation's own judging gives a step its stylesheet
        assertThat(score(Attempted.of(XSLT, "<in/>", new StepResult(OUTPUT, List.of()), null, null)))
                .isEqualTo(1.0);
    }

    @Test
    void aParserIsNotScannedForTies() {
        final Attempted parser = new Attempted("DSParser", true, "a,b", new StepResult(OUTPUT, List.of()), null,
                RECORDS_JSONL);

        assertThat(score(parser)).isEqualTo(1.0);
    }

    private static double score(final Attempted step) {
        return new CompileScorer().score(null, step, null).orElseThrow().value();
    }

    private static StoredError fatal(final String message) {
        return new StoredError(Severity.FATAL_ERROR, null, new ElementId("xsltFilter"), message);
    }
}
