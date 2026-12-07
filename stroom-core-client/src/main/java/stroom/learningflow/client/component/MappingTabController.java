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

import stroom.alert.client.event.ConfirmEvent;
import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.learningflow.client.component.MappingTab.DraftAction;
import stroom.learningflow.shared.AttemptCriteria;
import stroom.learningflow.shared.LearnerRef;
import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingTried;
import stroom.learningflow.shared.MappingTryRequest;
import stroom.learningflow.shared.ReasonRequest;
import stroom.learningflow.shared.SupervisorAttempt;
import stroom.learningflow.shared.SupervisorResource;
import stroom.preferences.client.DateTimeFormatter;
import stroom.util.shared.NullSafe;
import stroom.util.shared.PageRequest;
import stroom.widget.component.client.Contexts;
import stroom.widget.component.client.Controller;

import com.google.gwt.core.client.GWT;
import com.google.gwt.user.client.Timer;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.web.bindery.event.shared.EventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/// Controls a pipeline's Mapping tab ([MappingTab]), where a person reviews a translation learned as a mapping
/// by seeing, a record at a time, the record, the mapping and what the record became.
///
/// For the chosen Smart Pipeline element it lists the translations there are to see ([MappingChoice]): each
/// draft awaiting review, then the translation in use. The chosen one is run again over the stream it learned
/// from, on the server, which also works out what each part of the mapping read
/// ([SupervisorResource#fetchMapping]). A draft can be approved or sent back from the tab, through the same
/// requests as on the Learning Status tab.
///
/// As on the Quality Assurance tab, access follows the pipeline's permissions, the owner passes in the
/// pipeline's Smart Pipeline elements as found by the Learning Status tab, and the tab is read when it is shown
/// and when another element or translation is chosen, not on a timer. The only timers are the one that shows the
/// steps of a record being stepped through ([StepThrough]) and the one that waits for a person to stop typing
/// before running a record with values changed ([SupervisorResource#tryMapping]); both stop when the tab is
/// disposed.
public class MappingTabController extends Controller {

    private static final SupervisorResource SUPERVISOR_RESOURCE = GWT.create(SupervisorResource.class);
    /// Said where an element has no translation to show.
    static final String NOTHING_TO_SHOW = "There is nothing to show yet: this element has no draft awaiting "
                                          + "review and no translation in use.";
    private static final int RUNS = 50;
    /// How long each step of stepping through a record is shown for.
    static final int STEP_MS = 900;
    /// How long after a value is changed the record is run, so that it is run once a person stops typing.
    static final int TRY_MS = 400;

    private final MappingTab view;
    private final RestFactory restFactory;
    private final DateTimeFormatter dateTimeFormatter;
    private final Provider<SupervisorPromptController> promptProvider;
    private DocRef pipeline;
    private List<PipelineAiElement> elements = List.of();
    private PipelineAiElement chosen;
    private MappingChoice translation;
    private boolean showing;
    /// A counter identifying the latest request, so that replies to an earlier, slower one are ignored.
    private int asked;
    /// Shows the steps of a record one after another, each for [#STEP_MS].
    private final Timer stepper;
    /// How many steps the record being stepped through has, and the next to show.
    private int stepCount;
    private int nextStep;
    /// Runs the record shown with its values changed, [#TRY_MS] after the last change.
    private final Timer trier;
    /// The record whose values were changed, and the values, waiting for [#trier].
    private MappingPreviewRecord tryBase;
    private List<MappingPreviewField> tryChanges = List.of();
    /// A counter identifying the latest record tried, so that replies to an earlier, slower one are ignored.
    private int tries;

    /// Made by GIN.
    ///
    /// @param eventBus          The application's event bus.
    /// @param view              The tab.
    /// @param restFactory       Makes REST requests.
    /// @param dateTimeFormatter Formats dates and times in the user's preferred format.
    /// @param promptProvider    Makes the dialog that asks for notes when a draft is sent back.
    @Inject
    public MappingTabController(final EventBus eventBus,
                                final MappingTab view,
                                final RestFactory restFactory,
                                final DateTimeFormatter dateTimeFormatter,
                                final Provider<SupervisorPromptController> promptProvider) {
        super(eventBus);
        this.view = view;
        this.restFactory = restFactory;
        this.dateTimeFormatter = dateTimeFormatter;
        this.promptProvider = promptProvider;
        initWidget(view);
        watch(Contexts.READ_ONLY, view::setReadOnly);
        view.setOnElement(element -> {
            if (element != null && !element.equals(chosen)) {
                chosen = element;
                translation = null;
                refresh();
            }
        });
        view.setOnTranslation(choice -> {
            if (choice != null && !choice.equals(translation)) {
                translation = choice;
                readPreview(++asked);
            }
        });
        view.setOnAction(this::act);
        stepper = new Timer() {
            @Override
            public void run() {
                if (nextStep < stepCount) {
                    view.showStep(nextStep++);
                } else {
                    cancel();
                    view.endSteps();
                }
            }
        };
        onDispose(stepper::cancel);
        trier = new Timer() {
            @Override
            public void run() {
                tryRecord();
            }
        };
        onDispose(trier::cancel);
        view.setOnTry((base, changes) -> {
            trier.cancel();
            // A reply to an earlier change is no longer wanted
            tries++;
            if (base != null && !changes.isEmpty()) {
                tryBase = base;
                tryChanges = changes;
                trier.schedule(TRY_MS);
            }
        });
        view.setOnStepping(start -> {
            stepper.cancel();
            if (start) {
                step();
            } else {
                view.endSteps();
            }
        });
    }

    // Runs the record whose values were changed through the translation, on the server
    private void tryRecord() {
        final MappingChoice choice = translation;
        final MappingPreviewRecord base = tryBase;
        if (choice == null || base == null) {
            return;
        }
        final int request = ++tries;
        final MappingTryRequest tryRequest = new MappingTryRequest(base.getNumber(), base.getParsed(), tryChanges);
        restFactory
                .create(SUPERVISOR_RESOURCE)
                .method(resource -> resource.tryMapping(choice.getRun().getId(), tryRequest))
                .onSuccess(tried -> {
                    if (request == tries) {
                        view.showTried(base, tried);
                    }
                })
                .onFailure(error -> {
                    if (request == tries) {
                        view.showTried(base, MappingTried.refused(error.getMessage()));
                    }
                })
                .owner(this)
                .taskMonitorFactory(taskMonitor())
                .exec();
    }

    // Steps through the record shown, a step at a time; or, for someone who prefers reduced motion, shows every
    // step at once
    private void step() {
        if (prefersReducedMotion()) {
            view.showAllSteps();
            return;
        }
        stepCount = view.beginSteps();
        nextStep = 0;
        if (stepCount > 0) {
            view.showStep(nextStep++);
            stepper.scheduleRepeating(STEP_MS);
        }
    }

    private static native boolean prefersReducedMotion() /*-{
        return !!($wnd.matchMedia && $wnd.matchMedia("(prefers-reduced-motion: reduce)").matches);
    }-*/;

    /// Sets the pipeline and its Smart Pipeline elements, as found by the Learning Status tab. The element
    /// chosen before stays chosen if it is still present; otherwise the first is chosen.
    ///
    /// @param pipelineRef The pipeline.
    /// @param found       The pipeline's Smart Pipeline elements; empty if it has none.
    public void setElements(final DocRef pipelineRef, final List<PipelineAiElement> found) {
        pipeline = pipelineRef;
        elements = new ArrayList<>(found);
        final String before = NullSafe.get(chosen, PipelineAiElement::getId);
        chosen = elements.stream()
                .filter(element -> element.getId().equals(before))
                .findFirst()
                .orElse(elements.isEmpty()
                        ? null
                        : elements.get(0));
        view.setElements(elements, chosen);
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

    /// Reads the chosen element's translations again, and shows the chosen one.
    public void refresh() {
        final PipelineAiElement element = chosen;
        if (pipeline == null || element == null) {
            return;
        }
        if (element.getDocument() == null) {
            view.setTranslations(List.of(), null);
            view.setDraft(null);
            view.showNothing(PipelineAiTabController.NO_DOCUMENT);
            return;
        }
        final int request = ++asked;
        final LearnerRef learner = new LearnerRef(pipeline.getUuid(), element.getId());
        restFactory
                .create(SUPERVISOR_RESOURCE)
                .method(resource -> resource.findAttempts(AttemptCriteria.forLearner(new PageRequest(0, RUNS),
                        learner)))
                .onSuccess(page -> {
                    if (request == asked) {
                        choose(MappingChoice.of(NullSafe.list(page.getValues())));
                        readPreview(request);
                    }
                })
                .owner(this)
                .taskMonitorFactory(taskMonitor())
                .exec();
    }

    // Keeps the translation chosen before where it is still offered; otherwise chooses the first
    private void choose(final List<MappingChoice> choices) {
        final MappingChoice before = translation;
        translation = choices.stream()
                .filter(choice -> choice.equals(before))
                .findFirst()
                .orElse(choices.isEmpty()
                        ? null
                        : choices.get(0));
        view.setTranslations(choices, translation);
    }

    private void readPreview(final int request) {
        final MappingChoice choice = translation;
        if (choice == null) {
            view.setDraft(null);
            view.showNothing(NOTHING_TO_SHOW);
            return;
        }
        view.setDraft(choice.isDraft()
                ? draftText(choice.getRun())
                : null);
        restFactory
                .create(SUPERVISOR_RESOURCE)
                .method(resource -> resource.fetchMapping(choice.getRun().getId()))
                .onSuccess(preview -> {
                    if (request == asked) {
                        view.showPreview(preview);
                    }
                })
                .onFailure(error -> {
                    if (request == asked) {
                        view.showNothing("It couldn't be run again: " + error.getMessage());
                    }
                })
                .owner(this)
                .taskMonitorFactory(taskMonitor())
                .exec();
    }

    // What a draft is: which run wrote it, when, and how it scored
    private String draftText(final SupervisorAttempt run) {
        return "Run " + run.getId() + " learned this draft on "
               + dateTimeFormatter.format(run.getUpdateTimeMs())
               + (run.getScore() == null
                ? ""
                : ", scoring " + PlainWords.percent(run.getScore()))
               + ". It waits for someone to approve it or send it back.";
    }

    private void act(final DraftAction action) {
        final MappingChoice choice = translation;
        if (choice == null || !choice.isDraft()) {
            return;
        }
        final long id = choice.getRun().getId();
        if (action == DraftAction.APPROVE) {
            final String question = Evidence.approveQuestion(choice.getRun().getEvidence())
                                    + ReviewChecklist.unticked(view.getUnticked(), view.getChecklistSize());
            ConfirmEvent.fire(this, question, ok -> {
                if (ok) {
                    call(resource -> resource.approve(id));
                }
            });
        } else {
            promptProvider.get().ask(this,
                    "Send this translation back",
                    "What should be different about it? It is discarded, and the feed is learned again from its "
                    + "next stream. What you write is kept as a note for this feed, so every question asked about "
                    + "it from now on carries it. Leave it empty to learn again without a note.",
                    notes -> call(resource -> resource.sendBack(id, new ReasonRequest(notes))));
        }
    }

    // Approves or sends back the draft, then reads the element's translations again
    private void call(final Function<SupervisorResource, SupervisorAttempt> request) {
        restFactory
                .create(SUPERVISOR_RESOURCE)
                .method(request::apply)
                .onSuccess(done -> {
                    translation = null;
                    refresh();
                })
                .owner(this)
                .taskMonitorFactory(taskMonitor())
                .exec();
    }
}
