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

package stroom.learningflow.scenario;

import stroom.docref.DocRef;
import stroom.learningflow.extraction.ExtractionCorpus.Golden;
import stroom.learningflow.pack.DemoDocument;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.stage.Decision.Promoted;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.StageRun;
import stroom.pipeline.shared.XsltDoc;
import stroom.pipeline.shared.data.PipelineProperty;
import stroom.processor.api.DeferTaskException;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// A served translation that meets a record matching two of its template rules at the same priority stops,
/// and the stream waits for the translation to be relearned, rather than the record being given to
/// whichever template comes last (proposal A2 in `docs/learning-flow-translation-review.md`).
///
/// The tie here comes from a hand edit, which is stored without the setting that makes Saxon stop on a tie:
/// serving adds it whatever the document says.
class TestATiedTranslationIsRelearned {

    private static final String FEED = "DOOR-ACCESS";
    private static final String PIPELINE = "pipeline-1";
    private static final Golden CSV = Scenarios.corpus("001_csv_with_header");
    private static final String MIXED = Scenarios.resource("csv-mixed.csv");
    private static final String TRANSLATES_BOTH = Scenarios.resource("csv-logon.xsl");

    /// The same translation, with its record template written as a path, and a second template for logoffs
    /// that ties with it: both have the default priority 0.5.
    private static final String TIED = TRANSLATES_BOTH
            .replace("<xsl:template match=\"record\">",
                    "<xsl:template match=\"records/record[data[@name='what']/@value = 'logoff']\"/>\n"
                    + "  <xsl:template match=\"records/record\">");

    @Test
    void aTieMetWhileServingDefersTheStreamAndMarksTheLearner() {
        assertThat(TIED).describedAs("the edit applied").isNotEqualTo(TRANSLATES_BOTH);
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = DemoDocument.configure(Scenarios.document())
                .uuid("doc-1").name("door").heldOutFraction(0.0).build();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc);
        edit(scenarios, learned.getPipeline(), TIED);

        assertThatThrownBy(() -> scenarios.stage(document -> Script.of(), scenarios.learnerBindings)
                .stream(doc, Scenarios.LEARNER, learned, stream(2L, MIXED), new TextSink()))
                .isInstanceOf(DeferTaskException.class);

        assertThat(scenarios.deferrals.of(Scenarios.LEARNER, 2L)).isPresent();
        assertThat(scenarios.states.relearnReason(Scenarios.LEARNER))
                .describedAs("the reason is the error that stopped it, not the records it did not read")
                .hasValueSatisfying(reason -> assertThat(reason)
                        .startsWith("The translation stopped")
                        .contains("Ambiguous rule match"));
    }

    private static Binding learn(final Scenarios scenarios, final LearningFlowDoc doc) {
        final Script script = scenarios.script(CSV.configuration(), TRANSLATES_BOTH)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(TRANSLATES_BOTH));
        final StageRun run = scenarios.process(script, doc, stream(1L, CSV.input())).learned();
        script.verifyExhausted();
        assertThat(run.decision()).describedAs(run.decision().toString()).isInstanceOf(Promoted.class);
        return ((Promoted) run.decision()).binding();
    }

    // Edits the fragment's stylesheet by hand, writing straight to the store as the XSLT editor does
    private static void edit(final Scenarios scenarios, final DocRef fragment, final String xslt) {
        final DocRef ref = scenarios.stores.pipelines.readDocument(fragment).getPipelineData().getAddedProperties()
                .stream()
                .map(PipelineProperty::getValue)
                .filter(value -> value != null && value.getEntity() != null
                                 && XsltDoc.TYPE.equals(value.getEntity().getType()))
                .map(value -> value.getEntity())
                .findFirst()
                .orElseThrow();
        scenarios.stores.xslts.writeDocument(scenarios.stores.xslts.readDocument(ref).copy().data(xslt).build());
    }

    private static Input stream(final long id, final String data) {
        return new Input(id, FEED, "Raw Events", Map.of(), data, PIPELINE);
    }
}
