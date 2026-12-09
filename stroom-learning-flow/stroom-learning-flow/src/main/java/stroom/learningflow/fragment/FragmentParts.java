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
import stroom.pipeline.factory.ElementRegistryFactory;
import stroom.pipeline.shared.PipelineDoc;
import stroom.pipeline.shared.data.PipelineData;
import stroom.pipeline.shared.data.PipelineElement;
import stroom.pipeline.shared.data.PipelineLink;
import stroom.pipeline.shared.data.PipelineProperty;

import jakarta.inject.Inject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Describes a learned fragment pipeline for a person reviewing it: the documents its elements use, in the
/// order they run, and whether it can be stepped through on its own.
///
/// A fragment is a single chain from its `Source` element (see [FragmentWriter]), so its elements are read by
/// following the links from there. Only the fragment's own elements, links and properties are read, because
/// a learned fragment inherits from no other pipeline.
public class FragmentParts {

    private final PipelineStore pipelineStore;
    private final ElementRegistryFactory elementRegistryFactory;

    @Inject
    public FragmentParts(final PipelineStore pipelineStore,
                         final ElementRegistryFactory elementRegistryFactory) {
        this.pipelineStore = pipelineStore;
        this.elementRegistryFactory = elementRegistryFactory;
    }

    /// Describes a fragment.
    ///
    /// @param fragment The fragment pipeline.
    /// @return The fragment, the documents it uses and whether it can be stepped; [DraftSummary#gone()] if
    ///         the pipeline no longer exists.
    public DraftSummary describe(final DocRef fragment) {
        final PipelineDoc doc = fragment == null
                ? null
                : pipelineStore.readDocument(fragment);
        if (doc == null || doc.getPipelineData() == null) {
            return DraftSummary.gone();
        }
        final PipelineData data = doc.getPipelineData();
        final List<PipelineElement> chain = chain(data);
        final List<DocRef> documents = new ArrayList<>();
        for (final PipelineElement element : chain) {
            for (final PipelineProperty property : data.getAddedProperties()) {
                if (element.getId().equals(property.getElement())
                    && property.getValue() != null
                    && property.getValue().getEntity() != null) {
                    documents.add(property.getValue().getEntity());
                }
            }
        }
        // Stepping reads the stream through the fragment's first element, so that element must parse it
        final boolean steppable = !chain.isEmpty()
                                  && ReplayUnits.parses(elementRegistryFactory.get(), chain.get(0).getType());
        return new DraftSummary(new DocRef(PipelineDoc.TYPE, fragment.getUuid(), doc.getName()), documents,
                steppable);
    }

    /// The fragment's elements after its source, in the order they run. A link to an element the fragment does
    /// not define, or a loop, ends the chain where it is found.
    ///
    /// @param data The fragment's own pipeline data.
    /// @return Its elements in the order they run; empty if nothing is linked from its source.
    static List<PipelineElement> chain(final PipelineData data) {
        final Map<String, PipelineElement> elements = new HashMap<>();
        for (final PipelineElement element : data.getAddedElements()) {
            elements.put(element.getId(), element);
        }
        final Map<String, String> next = new HashMap<>();
        for (final PipelineLink link : data.getAddedLinks()) {
            next.putIfAbsent(link.getFrom(), link.getTo());
        }
        final List<PipelineElement> chain = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        for (String id = next.get(PipelineRuns.SOURCE); id != null && seen.add(id); id = next.get(id)) {
            final PipelineElement element = elements.get(id);
            if (element == null) {
                break;
            }
            chain.add(element);
        }
        return chain;
    }
}
