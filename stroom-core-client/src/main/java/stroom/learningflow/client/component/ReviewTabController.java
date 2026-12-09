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
import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.learningflow.shared.RecordFilter;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.RecordReviewRequest;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.learningflow.shared.ReviseRequest;
import stroom.learningflow.shared.SupervisorResource;
import stroom.util.shared.NullSafe;
import stroom.util.shared.PageRequest;
import stroom.widget.component.client.Contexts;
import stroom.widget.component.client.Controller;

import com.google.gwt.core.client.GWT;
import com.google.gwt.view.client.AsyncDataProvider;
import com.google.gwt.view.client.HasData;
import com.google.gwt.view.client.Range;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/// Controls a pipeline's **Review** tab ([ReviewTab]), where a person reads what a Smart Pipeline's translation
/// wrote for a stream, record by record, marks the records it translated wrongly, and sends them back with a
/// note to have the translation revised.
///
/// As on the Quality Assurance tab, the owner passes in the pipeline's Smart Pipeline elements, as found by the
/// Learning Status tab ([PipelineAiElement]). The records are read a page at a time through the supervisor
/// resource, which also says which translations and streams may be chosen, and why nothing can be shown where
/// nothing can (e.g. to someone who may not view data). The tab is read when it is shown and when anything is
/// chosen; it is not refreshed on a timer, so that the records a person is reading do not move under them.
///
/// The records marked stay marked across pages and filters, and are forgotten when another element,
/// translation or stream is chosen, since they are that stream's records under that translation. Only their
/// numbers are sent: the server replays the stream to find them.
public class ReviewTabController extends Controller {

    private static final SupervisorResource SUPERVISOR_RESOURCE = GWT.create(SupervisorResource.class);

    private final ReviewTab view;
    private final RestFactory restFactory;
    private final AsyncDataProvider<ReviewedRecord> dataProvider;
    private DocRef pipeline;
    private List<PipelineAiElement> elements = List.of();
    private PipelineAiElement chosen;
    /// The translation and stream asked for; null for the server's default.
    private String bindingUuid;
    private Long streamId;
    /// The translation shown, as the server last said, which is what a revision is asked of.
    private ReviewTranslation shownTranslation;
    private RecordFilter filter = RecordFilter.ALL;
    private final Set<Integer> ticked = new TreeSet<>();
    private boolean showing;
    /// A counter identifying the latest request, so that replies to an earlier, slower one are ignored.
    private int asked;

    /// Made by GIN.
    ///
    /// @param eventBus    The application's event bus.
    /// @param view        The tab.
    /// @param restFactory Makes REST requests.
    @Inject
    public ReviewTabController(final EventBus eventBus,
                               final ReviewTab view,
                               final RestFactory restFactory) {
        super(eventBus);
        this.view = view;
        this.restFactory = restFactory;
        initWidget(view);
        dataProvider = new AsyncDataProvider<ReviewedRecord>() {
            @Override
            protected void onRangeChanged(final HasData<ReviewedRecord> display) {
                fetch(display.getVisibleRange());
            }
        };
        view.setDataProvider(dataProvider);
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
        view.setOnFilter(chosenFilter -> {
            if (chosenFilter != null && chosenFilter != filter) {
                filter = chosenFilter;
                // Already on the first page, showing it fires no range change, so the records are read again
                view.showFirstPage();
                refresh();
            }
        });
        view.setOnTick((number, mark) -> {
            if (mark) {
                ticked.add(number);
            } else {
                ticked.remove(number);
            }
            view.setTicked(ticked);
        });
        view.setOnSend(this::send);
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
            ticked.clear();
            view.setTicked(ticked);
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

    /// Reads the records shown again.
    public void refresh() {
        dataProvider.getDataDisplays().forEach(display -> fetch(display.getVisibleRange()));
    }

    // Chooses another translation or stream: what was marked was marked on the one before, so it is forgotten
    private void startAgain(final String translation, final Long stream) {
        bindingUuid = translation;
        streamId = stream;
        ticked.clear();
        view.setTicked(ticked);
        view.showFirstPage();
        refresh();
    }

    // Reads a page of the chosen element's records, with what may be chosen besides
    private void fetch(final Range range) {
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
        final RecordReviewRequest asking = new RecordReviewRequest(bindingUuid, streamId, filter,
                new PageRequest(range.getStart(), range.getLength()));
        restFactory
                .create(SUPERVISOR_RESOURCE)
                .method(resource -> resource.reviewRecords(pipelineUuid, element.getId(), asking))
                .onSuccess(page -> {
                    if (request == asked) {
                        show(page);
                    }
                })
                .owner(this)
                .taskMonitorFactory(view.getTaskMonitor())
                .exec();
    }

    private void show(final RecordReviewPage page) {
        // What was shown is what further pages and a revision are asked of
        bindingUuid = page.getBindingUuid();
        streamId = page.getStreamId();
        shownTranslation = NullSafe.list(page.getTranslations()).stream()
                .filter(translation -> translation.getBindingUuid().equals(page.getBindingUuid()))
                .findFirst()
                .orElse(null);
        view.showChoices(page, filter);
        final List<ReviewedRecord> rows = NullSafe.list(page.getRecords());
        dataProvider.updateRowData(page.getOffset(), rows);
        dataProvider.updateRowCount(page.getShown(), true);
    }

    // Asks for the translation shown to be revised with the records marked and the note, once the user confirms
    private void send() {
        final PipelineAiElement element = chosen;
        final ReviewTranslation translation = shownTranslation;
        if (pipeline == null || element == null || translation == null || streamId == null) {
            return;
        }
        final String note = NullSafe.isBlankString(view.getNote())
                ? null
                : view.getNote().trim();
        final List<Integer> marked = new ArrayList<>(ticked);
        final String pipelineUuid = pipeline.getUuid();
        final ReviseRequest revise = new ReviseRequest(translation.getBindingUuid(), streamId, marked, note);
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
                                + "records you marked are kept, so you can try again.",
                                null))
                        .owner(this)
                        .taskMonitorFactory(taskMonitor())
                        .exec();
            }
        });
    }
}
