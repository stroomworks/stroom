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

package stroom.learningflow.fragment;

import stroom.docref.DocRef;
import stroom.learningflow.shared.DraftSummary;
import stroom.pipeline.PipelineStore;
import stroom.pipeline.factory.ElementRegistry;
import stroom.pipeline.factory.ElementRegistryFactory;
import stroom.pipeline.shared.PipelineDoc;
import stroom.pipeline.shared.data.PipelineDataBuilder;
import stroom.pipeline.shared.data.PipelineElement;
import stroom.pipeline.shared.data.PipelineElementType;
import stroom.pipeline.shared.data.PipelineProperty;
import stroom.pipeline.shared.data.PipelinePropertyValue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests how a learned fragment is described to a person reviewing it.
class TestFragmentParts {

    private static final DocRef FRAGMENT = new DocRef(PipelineDoc.TYPE, "fragment-1", "FIREWALL learned");
    private static final DocRef TEXT_CONVERTER = new DocRef("TextConverter", "tc-1", "FIREWALL learned-dsParser");
    private static final DocRef XSLT = new DocRef("XSLT", "xslt-1", "FIREWALL learned-xsltFilter");

    private final PipelineStore pipelineStore = Mockito.mock(PipelineStore.class);
    private final ElementRegistry registry = Mockito.mock(ElementRegistry.class);
    private FragmentParts parts;

    @BeforeEach
    void setUp() {
        Mockito.when(registry.getElementType("DSParser")).thenReturn(type("DSParser",
                PipelineElementType.ROLE_PARSER, PipelineElementType.ROLE_HAS_TARGETS));
        Mockito.when(registry.getElementType("SplitFilter")).thenReturn(type("SplitFilter",
                PipelineElementType.ROLE_TARGET, PipelineElementType.ROLE_HAS_TARGETS));
        Mockito.when(registry.getElementType("XSLTFilter")).thenReturn(type("XSLTFilter",
                PipelineElementType.ROLE_TARGET, PipelineElementType.ROLE_HAS_TARGETS));
        final ElementRegistryFactory registryFactory = Mockito.mock(ElementRegistryFactory.class);
        Mockito.when(registryFactory.get()).thenReturn(registry);
        parts = new FragmentParts(pipelineStore, registryFactory);
    }

    /// A fragment for raw text starts with its parser, so it can be stepped through, and its documents are
    /// listed in the order its elements run, whatever order its properties were saved in.
    @Test
    void aFragmentForRawTextIsSteppableAndListsItsDocumentsInChainOrder() {
        stored(new PipelineDataBuilder()
                .addElement(new PipelineElement(PipelineRuns.SOURCE, PipelineRuns.SOURCE))
                .addElement(new PipelineElement("dsParser", "DSParser"))
                .addElement(new PipelineElement("xsltFilter", "XSLTFilter"))
                .addLink(PipelineRuns.SOURCE, "dsParser")
                .addLink("dsParser", "xsltFilter")
                .addProperty(new PipelineProperty("xsltFilter", "xslt", new PipelinePropertyValue(XSLT)))
                .addProperty(new PipelineProperty("dsParser", "textConverter",
                        new PipelinePropertyValue(TEXT_CONVERTER))));

        final DraftSummary described = parts.describe(FRAGMENT);

        assertThat(described.getFragment()).isEqualTo(FRAGMENT);
        assertThat(described.getDocuments()).containsExactly(TEXT_CONVERTER, XSLT);
        assertThat(described.isSteppable()).isTrue();
    }

    /// A fragment for input that is already XML starts with a split filter, with no parser of its own, so
    /// Stroom's stepping can't read a stream through it. Properties that aren't documents aren't listed.
    @Test
    void aFragmentForXmlInputIsNotSteppable() {
        stored(new PipelineDataBuilder()
                .addElement(new PipelineElement(PipelineRuns.SOURCE, PipelineRuns.SOURCE))
                .addElement(new PipelineElement("splitFilter", "SplitFilter"))
                .addElement(new PipelineElement("xsltFilter", "XSLTFilter"))
                .addLink(PipelineRuns.SOURCE, "splitFilter")
                .addLink("splitFilter", "xsltFilter")
                .addProperty(new PipelineProperty("splitFilter", "splitDepth", new PipelinePropertyValue(2)))
                .addProperty(new PipelineProperty("xsltFilter", "xslt", new PipelinePropertyValue(XSLT))));

        final DraftSummary described = parts.describe(FRAGMENT);

        assertThat(described.getDocuments()).containsExactly(XSLT);
        assertThat(described.isSteppable()).isFalse();
    }

    /// A fragment that has been deleted, or a session that names none, has nothing to describe.
    @Test
    void aMissingFragmentIsGone() {
        assertThat(parts.describe(FRAGMENT)).isEqualTo(DraftSummary.gone());
        assertThat(parts.describe(null)).isEqualTo(DraftSummary.gone());
    }

    /// A fragment whose source leads nowhere, or whose links loop, is described as far as its chain goes,
    /// rather than failing the review.
    @Test
    void aBrokenChainIsDescribedAsFarAsItGoes() {
        stored(new PipelineDataBuilder()
                .addElement(new PipelineElement(PipelineRuns.SOURCE, PipelineRuns.SOURCE))
                .addElement(new PipelineElement("dsParser", "DSParser"))
                .addElement(new PipelineElement("xsltFilter", "XSLTFilter"))
                .addLink(PipelineRuns.SOURCE, "dsParser")
                .addLink("dsParser", "xsltFilter")
                .addLink("xsltFilter", "dsParser")
                .addProperty(new PipelineProperty("dsParser", "textConverter",
                        new PipelinePropertyValue(TEXT_CONVERTER))));

        assertThat(parts.describe(FRAGMENT).getDocuments()).containsExactly(TEXT_CONVERTER);

        stored(new PipelineDataBuilder()
                .addElement(new PipelineElement(PipelineRuns.SOURCE, PipelineRuns.SOURCE)));

        final DraftSummary empty = parts.describe(FRAGMENT);
        assertThat(empty.getDocuments()).isEmpty();
        assertThat(empty.isSteppable()).isFalse();
    }

    private void stored(final PipelineDataBuilder data) {
        Mockito.when(pipelineStore.readDocument(FRAGMENT)).thenReturn(PipelineDoc.builder()
                .uuid(FRAGMENT.getUuid())
                .name(FRAGMENT.getName())
                .pipelineData(data.build())
                .build());
    }

    private static PipelineElementType type(final String name, final String... roles) {
        return new PipelineElementType(name, name, null, roles, null);
    }
}
