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

package stroom.learningflow;

import stroom.docref.DocRef;
import stroom.learningflow.extraction.JsonStep;
import stroom.learningflow.fragment.FragmentOutput;
import stroom.learningflow.fragment.FragmentRunner;
import stroom.learningflow.fragment.FragmentTap;
import stroom.learningflow.fragment.FragmentWriter;
import stroom.learningflow.fragment.PipelineFragmentRunner;
import stroom.learningflow.fragment.ServedStream;
import stroom.learningflow.fragment.StoppedRun;
import stroom.learningflow.learning.LearnedStep;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.scenario.Scenarios;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.RecordBoundary;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.TemplateTies;
import stroom.pipeline.PipelineStore;
import stroom.pipeline.errorhandler.ErrorReceiverProxy;
import stroom.pipeline.factory.ElementRegistryFactory;
import stroom.pipeline.factory.InjectedCode;
import stroom.pipeline.factory.PipelineDataCache;
import stroom.pipeline.factory.PipelineFactory;
import stroom.pipeline.shared.XsltDoc;
import stroom.pipeline.shared.data.PipelineProperty;
import stroom.pipeline.stepping.capture.HeadlessCapture;
import stroom.pipeline.xslt.XsltStore;
import stroom.task.api.TaskContextFactory;
import stroom.test.AbstractProcessIntegrationTest;
import stroom.util.pipeline.scope.PipelineScopeRunnable;
import stroom.util.shared.DocPath;
import stroom.util.shared.StoredError;

import jakarta.inject.Inject;
import jakarta.inject.Provider;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests, through Stroom's real XSLT filter, that a served learned stylesheet stops on a record matching two
/// of its template rules at the same priority, and says which record, rather than giving the record to
/// whichever template comes last (proposal A2 in `docs/learning-flow-translation-review.md`).
///
/// The stylesheet is stored without the setting that makes Saxon stop, as a hand edit or a translation
/// learned before the setting existed would be, so this also shows that serving adds it whatever the
/// document says.
class TestATieStopsTheServedRun extends AbstractProcessIntegrationTest {

    private static final DocPath FOLDER = DocPath.fromParts("Learning Flow", "TIE");
    private static final String DOCUMENT = Scenarios.resource("records.json");
    private static final String XSLT = Scenarios.resource("records.xsl");
    private static final RecordBoundary BOUNDARY = RecordBoundary.ofArray("events").atDepth(3);

    /// records.xsl with its record template written as a path, and a template for logins that ties with it:
    /// both have the default priority 0.5. The first record is a login.
    private static final String TIED = XSLT.replace("<xsl:template match=\"map\">",
            "<xsl:template match=\"array/map[string[@key = 'kind'] = 'login']\"><Event/></xsl:template>\n"
            + "  <xsl:template match=\"array/map\">");

    @Inject
    private FragmentWriter fragmentWriter;
    @Inject
    private PipelineStore pipelineStore;
    @Inject
    private PipelineDataCache pipelineDataCache;
    @Inject
    private XsltStore xsltStore;
    @Inject
    private ElementRegistryFactory elementRegistryFactory;
    @Inject
    private Provider<PipelineFactory> pipelineFactoryProvider;
    @Inject
    private Provider<HeadlessCapture> headlessCaptureProvider;
    @Inject
    private Provider<ErrorReceiverProxy> errorReceiverProvider;
    @Inject
    private Provider<FragmentOutput> fragmentOutputProvider;
    @Inject
    private Provider<FragmentTap> fragmentTapProvider;
    @Inject
    private Provider<InjectedCode> injectedCodeProvider;
    @Inject
    private TaskContextFactory taskContextFactory;
    @Inject
    private PipelineScopeRunnable pipelineScopeRunnable;

    @Test
    void aTiedStylesheetStopsOnTheRecordAndSaysWhich() {
        assertThat(TIED).describedAs("the edit applied").isNotEqualTo(XSLT);

        final ServedStream served = serve(TIED, "tied-v1");

        assertThat(served.stopped()).describedAs(served.toString()).isPresent();
        final StoppedRun stop = served.stopped().orElseThrow();
        assertThat(stop.error().getMessage()).startsWith(TemplateTies.ERROR_CODE + ": Ambiguous rule match");
        assertThat(stop.index()).describedAs("the first record is the first login").isZero();
        assertThat(stop.record()).contains("alice");
        assertThat(stop.error().getElementId().getId())
                .describedAs("the stop is the transform's, although the parser reports the failure too")
                .isEqualTo("xsltFilter");
        assertThat(served.diagnostics())
                .extracting(StoredError::getMessage)
                .describedAs("Saxon's message is explained")
                .contains(TemplateTies.EXPLANATION);
        assertThat(served.diagnostics())
                .filteredOn(error -> "xsltFilter".equals(error.getElementId().getId()))
                .extracting(StoredError::getMessage)
                .filteredOn(message -> message.contains("Ambiguous rule match"))
                .describedAs("the transform logs the failure once")
                .hasSize(1);
    }

    @Test
    void theSameStylesheetWithoutTheTieIsServedInFull() {
        final ServedStream served = serve(XSLT, "untied-v1");

        assertThat(served.stopped()).isEmpty();
        assertThat(served.records()).isPositive();
    }

    private ServedStream serve(final String stylesheet, final String name) {
        final List<LearnedStep> chain = List.of(
                new LearnedStep(new JsonStep(), null, new StepResult("<map/>", List.of()), null),
                new LearnedStep(new StandInXsltStep(), XSLT, new StepResult("<Events/>", List.of()), null));
        final AtomicReference<ServedStream> served = new AtomicReference<>();
        pipelineScopeRunnable.scopeRunnable(() -> {
            final DocRef fragment = fragmentWriter.write(FOLDER, name, chain, BOUNDARY);
            // Stored as given, without the setting, as a hand edit would be
            final DocRef xsltRef = pipelineStore.readDocument(fragment).getPipelineData().getAddedProperties()
                    .stream()
                    .map(PipelineProperty::getValue)
                    .filter(value -> value != null && value.getEntity() != null
                                     && XsltDoc.TYPE.equals(value.getEntity().getType()))
                    .map(value -> value.getEntity())
                    .findFirst()
                    .orElseThrow();
            xsltStore.writeDocument(xsltStore.readDocument(xsltRef).copy().data(stylesheet).build());

            final FragmentRunner runner = new PipelineFragmentRunner(pipelineStore, pipelineDataCache,
                    elementRegistryFactory, pipelineFactoryProvider, headlessCaptureProvider, errorReceiverProvider,
                    fragmentOutputProvider, fragmentTapProvider, injectedCodeProvider, taskContextFactory, xsltStore);
            served.set(runner.serve(fragment, new ByteArrayInputStream(DOCUMENT.getBytes(StandardCharsets.UTF_8)),
                    BOUNDARY, (index, record, parsed) -> new Verdict(List.of(), 1.0), null));
        });
        return served.get();
    }
}
