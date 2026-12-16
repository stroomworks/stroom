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

package stroom.pathways.client.presenter;

import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.pathways.client.presenter.PathwayEditPresenter.PathwayEditView;
import stroom.pathways.shared.PathwayAsAt;
import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.pathway.Pathway;
import stroom.query.api.TimeRanges;
import stroom.query.client.view.TimeRangeSelector;
import stroom.widget.tab.client.presenter.TabData;
import stroom.widget.tab.client.view.LinkTabBar;

import com.google.gwt.event.logical.shared.SelectionEvent;
import com.google.gwt.event.logical.shared.SelectionHandler;
import com.google.gwt.event.shared.HandlerRegistration;
import com.google.gwt.junit.GWTMockUtilities;
import com.google.web.bindery.event.shared.EventBus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

import java.util.function.Consumer;

class TestPathwayEditPresenter {

    private static final String NAME = "p";
    private static final DocRef DOC_REF = DocRef.builder().uuid("u").name("d").type(PathwaysDoc.TYPE).build();

    private MockedConstruction<TimeRangeSelector> selectors;
    private LinkTabBar tabBar;
    private SelectionHandler<TabData> tabHandler;
    private PathwayMutationListPresenter mutations;
    private PathwayViolationListPresenter violations;
    private PathwaysDoc doc;
    private PathwayAsAt asAt;
    private PathwayEditPresenter presenter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        GWTMockUtilities.disarm();
        selectors = Mockito.mockConstruction(TimeRangeSelector.class);
        final PathwayEditView view = Mockito.mock(PathwayEditView.class, Mockito.RETURNS_DEEP_STUBS);
        tabBar = Mockito.mock(LinkTabBar.class);
        Mockito.when(view.getTabBar()).thenReturn(tabBar);
        Mockito.when(tabBar.addSelectionHandler(Mockito.any())).thenAnswer(invocation -> {
            tabHandler = invocation.getArgument(0);
            return Mockito.mock(HandlerRegistration.class);
        });
        Mockito.doAnswer(invocation -> {
            invocation.<Runnable>getArgument(1).run();
            return null;
        }).when(view).setTreeShare(Mockito.anyDouble(), Mockito.any());
        mutations = Mockito.mock(PathwayMutationListPresenter.class, Mockito.RETURNS_DEEP_STUBS);
        violations = Mockito.mock(PathwayViolationListPresenter.class, Mockito.RETURNS_DEEP_STUBS);

        presenter = new PathwayEditPresenter(Mockito.mock(EventBus.class),
                view,
                Mockito.mock(PathwayTreePresenter.class, Mockito.RETURNS_DEEP_STUBS),
                Mockito.mock(ConstraintListPresenter.class),
                Mockito.mock(NodeInfoPresenter.class),
                mutations,
                Mockito.mock(PathwayPathListPresenter.class, Mockito.RETURNS_DEEP_STUBS),
                violations,
                Mockito.mock(RestFactory.class, Mockito.RETURNS_DEEP_STUBS));
        presenter.bind();
        presenter.onOpened();

        doc = Mockito.mock(PathwaysDoc.class);
        Mockito.when(doc.asDocRef()).thenReturn(DOC_REF);
        final Pathway pathway = Mockito.mock(Pathway.class);
        Mockito.when(pathway.getName()).thenReturn(NAME);
        asAt = Mockito.mock(PathwayAsAt.class);
        Mockito.when(asAt.getPathway()).thenReturn(pathway);
    }

    @AfterEach
    void tearDown() {
        selectors.close();
        GWTMockUtilities.restore();
    }

    @Test
    void changesTabDoesNotReadViolations() {
        show();

        Mockito.verify(mutations).read(Mockito.eq(DOC_REF), Mockito.eq(NAME), Mockito.eq(TimeRanges.TODAY),
                Mockito.any());
        Mockito.verify(violations, Mockito.never()).read(Mockito.any(), Mockito.any(), Mockito.any());
    }

    @Test
    void switchingToViolationsReadsThemOnce() {
        show();
        select("Violations");

        Mockito.verify(violations, Mockito.times(1)).read(DOC_REF, NAME, TimeRanges.TODAY);
    }

    @Test
    void switchingBackWithoutNewShowDoesNotReadAgain() {
        show();
        select("Violations");
        select("Changes");
        select("Violations");

        Mockito.verify(violations, Mockito.times(1)).read(Mockito.any(), Mockito.any(), Mockito.any());
    }

    @Test
    void showOnViolationsTabReadsViolationsBeforeChanges() {
        select("Violations");
        show();
        show();

        final InOrder inOrder = Mockito.inOrder(violations, mutations);
        for (int i = 0; i < 2; i++) {
            inOrder.verify(violations).read(DOC_REF, NAME, TimeRanges.TODAY);
            inOrder.verify(mutations).read(Mockito.eq(DOC_REF), Mockito.eq(NAME), Mockito.eq(TimeRanges.TODAY),
                    Mockito.any());
        }
        Mockito.verify(violations, Mockito.times(2)).read(Mockito.any(), Mockito.any(), Mockito.any());
    }

    private void show() {
        final Consumer<Consumer<PathwayAsAt>> first = reply -> reply.accept(asAt);
        presenter.read(doc, NAME, false, first);
    }

    @SuppressWarnings("unchecked")
    private void select(final String label) {
        final ArgumentCaptor<TabData> tabs = ArgumentCaptor.forClass(TabData.class);
        Mockito.verify(tabBar, Mockito.atLeastOnce()).addTab(tabs.capture());
        final TabData tab = tabs.getAllValues()
                .stream()
                .filter(candidate -> label.equals(candidate.getLabel()))
                .findFirst()
                .orElseThrow();
        final SelectionEvent<TabData> event = Mockito.mock(SelectionEvent.class);
        Mockito.when(event.getSelectedItem()).thenReturn(tab);
        tabHandler.onSelection(event);
    }
}
