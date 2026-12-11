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

package stroom.learningflow.client.component;

import stroom.alert.client.event.AlertEvent;
import stroom.alert.client.event.ConfirmEvent;
import stroom.data.client.component.ItemNavigatorController;
import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.RecordReviewRequest;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviseRequest;
import stroom.learningflow.shared.SupervisorResource;
import stroom.ui.config.client.UiConfigCache;
import stroom.util.shared.Count;
import stroom.util.shared.HasItems;
import stroom.util.shared.NullSafe;
import stroom.util.shared.OffsetRange;
import stroom.util.shared.PageRequest;
import stroom.widget.component.client.Contexts;
import stroom.widget.component.client.Controller;
import stroom.widget.datagrid.client.CriteriaUtil;
import stroom.widget.quickfilter.client.QuickFilterTooltipUtil;

import com.google.gwt.core.client.GWT;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/// Controls a pipeline's **Review** tab ([ReviewTab]), where a person reads what a Smart Pipeline's translation
/// learned to do with a stream, one row per mapping, marks the mappings it got wrong, and sends examples of them
/// back with a note to have the translation revised.
///
/// As on the Quality Assurance tab, the owner passes in the pipeline's Smart Pipeline elements, as found by the
/// Learning Status tab ([PipelineAiElement]). Everything is read through the supervisor resource in one request:
/// which translations and streams may be chosen, the mappings the quick filter admits, sorted as the grid says,
/// and one record of the mapping selected, which the navigator moves between. The server says why nothing can be
/// shown where nothing can (e.g. to someone who may not view data). The tab is read when it is shown and when
/// anything is chosen; it is not refreshed on a timer, so that what a person is reading does not move under them.
///
/// The mappings marked stay marked across sorting and filtering, and are forgotten when another element,
/// translation or stream is chosen, since they are that stream's under that translation. Only the numbers of
/// their example records are sent: the server replays the stream to find them.
public class ReviewTabController extends Controller {

    private static final SupervisorResource SUPERVISOR_RESOURCE = GWT.create(SupervisorResource.class);

    private final ReviewTab view;
    private final RestFactory restFactory;
    private final ItemNavigatorController navigator;
    private final Examples examples = new Examples();
    private DocRef pipeline;
    private List<PipelineAiElement> elements = List.of();
    private PipelineAiElement chosen;
    /// The translation and stream asked for; null for the server's default.
    private String bindingUuid;
    private Long streamId;
    /// The translation shown, as the server last said, which is what a revision is asked of.
    private ReviewTranslation shownTranslation;
    /// The mapping whose records are shown, and which of them; null for the server's first listed.
    private String mappingKey;
    private int exampleOffset;
    private int exampleCount;
    private final Map<String, ReviewedMapping> ticked = new LinkedHashMap<>();
    private boolean showing;
    /// A counter identifying the latest request, so that replies to an earlier, slower one are ignored.
    private int asked;

    /// Made by GIN.
    ///
    /// @param eventBus      The application's event bus.
    /// @param view          The tab.
    /// @param restFactory   Makes REST requests.
    /// @param navigator     Moves between the selected mapping's records.
    /// @param uiConfigCache The UI's configuration, for the quick filter's help.
    @Inject
    public ReviewTabController(final EventBus eventBus,
                               final ReviewTab view,
                               final RestFactory restFactory,
                               final ItemNavigatorController navigator,
                               final UiConfigCache uiConfigCache) {
        super(eventBus);
        this.view = view;
        this.restFactory = restFactory;
        initWidget(view);
        this.navigator = own(navigator).attach(view.getNavigator());
        this.navigator.setDisplay(examples);
        view.setOnElement(element -> {
            if (element != null && !element.equals(chosen)) {
                chosen = element;
                startAgain(null, null);
            }
        });
        view.setOnTranslation(translation -> {
            if (translation != null && !translation.getBindingUuid().equals(bindingUuid)) {
                startAgain(translation.getBindingUuid(), null);
            }
        });
        view.setOnStream(stream -> {
            if (stream != null && !Objects.equals(stream.getStreamId(), streamId)) {
                startAgain(bindingUuid, stream.getStreamId());
            }
        });
        // The mapping shown stays shown if the filter or sort still lists it, from its first record, since the
        // server may show another; it says which is shown
        view.setOnFilter(text -> relist());
        view.setOnSort(this::relist);
        view.setOnMapping(selected -> {
            if (selected != null && !selected.getKey().equals(mappingKey)) {
                mappingKey = selected.getKey();
                exampleOffset = 0;
                fetch(false);
            }
        });
        view.setOnTick((row, mark) -> {
            if (mark) {
                ticked.put(row.getKey(), row);
            } else {
                ticked.remove(row.getKey());
            }
            view.setTicked(ticked);
        });
        view.setOnSend(this::send);
        uiConfigCache.get(uiConfig -> {
            if (uiConfig != null) {
                view.registerPopupTextProvider(() -> QuickFilterTooltipUtil.createTooltip(
                        "Mappings Quick Filter",
                        ReviewedMapping.FIELD_DEFINITIONS,
                        uiConfig.getHelpUrlQuickFilter()));
            }
        }, taskMonitor());
        // Read only when the user can't edit the pipeline, so that nothing is offered that the server would refuse
        watch(Contexts.READ_ONLY, readOnly -> view.setReadOnly(Boolean.TRUE.equals(readOnly)));
    }

    /// Sets the pipeline and its Smart Pipeline elements, as found by the Learning Status tab. The element chosen
    /// before stays chosen if it is still present; otherwise the first is chosen.
    ///
    /// @param pipelineRef The pipeline.
    /// @param found       The pipeline's Smart Pipeline elements; empty if it has none.
    public void setElements(final DocRef pipelineRef, final List<PipelineAiElement> found) {
        final boolean samePipeline = pipeline != null && pipeline.getUuid().equals(pipelineRef.getUuid());
        pipeline = pipelineRef;
        elements = new ArrayList<>(found);
        final String before = NullSafe.get(chosen, PipelineAiElement::getId);
        final PipelineAiElement now = elements.stream()
                .filter(element -> element.getId().equals(before))
                .findFirst()
                .orElse(elements.isEmpty()
                        ? null
                        : elements.get(0));
        final boolean sameElement = samePipeline && now != null && now.getId().equals(before);
        chosen = now;
        view.setElements(elements, chosen);
        if (!sameElement) {
            bindingUuid = null;
            streamId = null;
            forgetMappings();
        }
        if (showing) {
            refresh();
        }
    }

    /// Tells the controller whether the tab is visible. The tab is read again each time it becomes visible.
    ///
    /// @param showing Whether this tab is the selected tab of the visible pipeline.
    public void setShowing(final boolean showing) {
        final boolean back = showing && !this.showing;
        this.showing = showing;
        if (back) {
            refresh();
        }
    }

    /// Reads what is shown again.
    public void refresh() {
        fetch(true);
    }

    // Lists the mappings again, filtered or sorted anew
    private void relist() {
        exampleOffset = 0;
        fetch(true);
    }

    // Chooses another translation or stream: what was marked was marked on the one before, so it is forgotten
    private void startAgain(final String translation, final Long stream) {
        bindingUuid = translation;
        streamId = stream;
        forgetMappings();
        refresh();
    }

    private void forgetMappings() {
        mappingKey = null;
        exampleOffset = 0;
        ticked.clear();
        view.setTicked(ticked);
        view.clearQuickFilter();
    }

    // Reads the mappings and a record of the one shown, with what may be chosen besides. Where only another
    // record of the same mapping is asked for, the list is left as it is, so that it doesn't move
    private void fetch(final boolean listing) {
        final PipelineAiElement element = chosen;
        if (!showing || pipeline == null || element == null) {
            return;
        }
        if (element.getDocument() == null) {
            view.showNothing(PipelineAiTabController.NO_DOCUMENT);
            return;
        }
        final int request = ++asked;
        final String pipelineUuid = pipeline.getUuid();
        final RecordReviewRequest asking = new RecordReviewRequest(bindingUuid, streamId,
                NullSafe.isBlankString(view.getQuickFilter())
                        ? null
                        : view.getQuickFilter().trim(),
                CriteriaUtil.createSortList(view.getSortList()),
                mappingKey,
                new PageRequest(exampleOffset, 1));
        navigator.setRefreshing(true);
        restFactory
                .create(SUPERVISOR_RESOURCE)
                .method(resource -> resource.reviewRecords(pipelineUuid, element.getId(), asking))
                .onSuccess(page -> {
                    if (request == asked) {
                        navigator.setRefreshing(false);
                        show(page, listing);
                    }
                })
                .onFailure(error -> {
                    if (request == asked) {
                        navigator.setRefreshing(false);
                        AlertEvent.fireError(this, "The review couldn't be read: " + error.getMessage(), null);
                    }
                })
                .owner(this)
                .taskMonitorFactory(view.getTaskMonitor())
                .exec();
    }

    private void show(final RecordReviewPage page, final boolean listing) {
        // What was shown is what further records and a revision are asked of
        bindingUuid = page.getBindingUuid();
        streamId = page.getStreamId();
        shownTranslation = NullSafe.list(page.getTranslations()).stream()
                .filter(translation -> translation.getBindingUuid().equals(page.getBindingUuid()))
                .findFirst()
                .orElse(null);
        mappingKey = page.getMappingKey();
        exampleOffset = page.getOffset();
        exampleCount = page.getShown();
        if (listing || page.getRefusal() != null) {
            view.showPage(page);
        }
        view.showExample(page);
        navigator.refreshNavigator();
    }

    // Asks for the translation shown to be revised with examples of the mappings marked and the note, once the
    // user confirms
    private void send() {
        final PipelineAiElement element = chosen;
        final ReviewTranslation translation = shownTranslation;
        if (pipeline == null || element == null || translation == null || streamId == null) {
            return;
        }
        final String note = NullSafe.isBlankString(view.getNote())
                ? null
                : view.getNote().trim();
        final List<ReviewedMapping> marked = new ArrayList<>(ticked.values());
        final List<Integer> numbers = new ArrayList<>(new TreeSet<>(marked.stream()
                .flatMap(mapping -> mapping.getExamples().stream())
                .toList()));
        final String pipelineUuid = pipeline.getUuid();
        final ReviseRequest revise = new ReviseRequest(translation.getBindingUuid(), streamId, numbers, note);
        ConfirmEvent.fire(this, ReviewWords.confirm(translation.isDraft(), marked, note != null), ok -> {
            if (ok) {
                restFactory
                        .create(SUPERVISOR_RESOURCE)
                        .method(resource -> resource.revise(pipelineUuid, element.getId(), revise))
                        .onSuccess(outcome -> {
                            ticked.clear();
                            view.setTicked(ticked);
                            view.clearNote();
                            AlertEvent.fireInfo(this, outcome.getSaid(), this::refresh);
                        })
                        // This request only opens the revision: the background worker asks the AI. So a failure
                        // here means nothing was asked or spent
                        .onFailure(error -> AlertEvent.fireError(this,
                                "The revision couldn't be asked for: " + error.getMessage(),
                                "Nothing has been asked of the AI, so nothing has been spent. Your note and the "
                                + "mappings you marked are kept, so you can try again.",
                                null))
                        .owner(this)
                        .taskMonitorFactory(taskMonitor())
                        .exec();
            }
        });
    }


    // --------------------------------------------------------------------------------


    // The selected mapping's records, one at a time, for the navigator
    private class Examples implements HasItems {

        @Override
        public String getName() {
            return "Example";
        }

        @Override
        public OffsetRange getItemRange() {
            return new OffsetRange(exampleOffset, 1);
        }

        @Override
        public void setItemNo(final long itemNo) {
            show(itemNo);
        }

        @Override
        public Count<Long> getTotalItemsCount() {
            return Count.exactly((long) exampleCount);
        }

        @Override
        public boolean areNavigationControlsVisible() {
            return exampleCount > 0;
        }

        @Override
        public int getMaxItemsPerPage() {
            return 1;
        }

        @Override
        public void firstPage() {
            show(0);
        }

        @Override
        public void nextPage() {
            show(exampleOffset + 1L);
        }

        @Override
        public void previousPage() {
            show(exampleOffset - 1L);
        }

        @Override
        public void lastPage() {
            show(exampleCount - 1L);
        }

        @Override
        public void refresh() {
            fetch(false);
        }

        private void show(final long offset) {
            exampleOffset = (int) Math.max(0, Math.min(offset, exampleCount - 1L));
            fetch(false);
        }
    }
}
