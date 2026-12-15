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
import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.learningflow.shared.LearningFlowResource;
import stroom.learningflow.shared.TargetSchemaLevel;
import stroom.learningflow.shared.TargetSchemaNode;
import stroom.util.shared.NullSafe;
import stroom.widget.component.client.Contexts;
import stroom.widget.component.client.Controller;
import stroom.widget.component.client.ControllerDialog;
import stroom.widget.component.client.HasControllerNode;
import stroom.widget.popup.client.DialogAction;
import stroom.widget.popup.client.PopupSize;
import stroom.widget.popup.client.PopupType;

import com.google.gwt.core.client.GWT;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/// Shows the dialog ([SchemaPathPicker]) that chooses a check's path from the Learning Flow's target schema, so
/// that nobody has to write one. The schema allows far too many paths to list at once (event-logging has some
/// quarter of a million), so the dialog asks the server for what it allows at one step at a time and offers
/// that, a step at a time from the record, as a check's path is written.
///
/// A path already written is opened where it leads, with its last step selected, where it is a plain path
/// the picker can walk; any other path is kept as it is, and the picker starts at the record. Where the
/// Learning Flow has no target schema, or it can't be read, the path is typed.
public class SchemaPathPickerController extends Controller {

    private static final LearningFlowResource RESOURCE = GWT.create(LearningFlowResource.class);
    static final String NO_SCHEMA = "This Learning Flow has no target schema to choose from. Type the path below.";
    static final String UNREADABLE = "The target schema can't be read. Type the path below.";
    static final String NOTHING_HERE = "Nothing here can be chosen.";

    private final SchemaPathPicker view;
    private final RestFactory restFactory;
    private DocRef schema;
    private SchemaPathKind kind = SchemaPathKind.TEXT;
    private List<String> steps = List.of();
    private TargetSchemaLevel level;
    private String filter = "";
    private String toSelect;

    /// Made by GIN.
    ///
    /// @param eventBus    The application's event bus.
    /// @param view        The dialog's content.
    /// @param restFactory Asks the server what the schema allows at a step.
    @Inject
    public SchemaPathPickerController(final EventBus eventBus,
                                      final SchemaPathPicker view,
                                      final RestFactory restFactory) {
        super(eventBus);
        this.view = view;
        this.restFactory = restFactory;
        initWidget(view);
        watch(Contexts.READ_ONLY, view::setReadOnly);
        view.setOnFilter(text -> {
            filter = NullSafe.trim(text);
            show();
        });
        view.setOnSelect(this::onSelect);
        view.setOnOpen(this::onOpen);
        view.setOnStep(step -> go(steps.subList(0, step), null));
    }

    /// Shows the picker as a dialog, owned by `opener` until it is closed. OK passes the path to `onOk`, unless
    /// it is blank, when an error is shown and the dialog stays open.
    ///
    /// @param opener  The controller that opens the dialog and owns it while it is shown.
    /// @param schema  The Learning Flow's target schema, or null where it has none.
    /// @param current The path already written, or null or blank for none.
    /// @param kind    What the path must lead to.
    /// @param onOk    Called with the path when OK is pressed.
    public void pick(final HasControllerNode opener,
                     final DocRef schema,
                     final String current,
                     final SchemaPathKind kind,
                     final Consumer<String> onOk) {
        this.schema = schema;
        this.kind = kind;
        view.setPath(current);
        final Optional<List<String>> written = SchemaPaths.steps(current);
        ControllerDialog.showOnce(opener, this)
                .popupType(PopupType.OK_CANCEL_DIALOG)
                .popupSize(PopupSize.resizable(720, 560))
                .caption(kind == SchemaPathKind.DATE_TIME
                        ? "Choose a Time Field"
                        : "Choose a Field")
                .onShow(e -> view.focus())
                .onHideRequest(e -> {
                    if (!e.isOk()) {
                        e.hide();
                        return;
                    }
                    final String path = NullSafe.trim(view.getPath());
                    if (path.isEmpty()) {
                        AlertEvent.fireError(this, "Choose a field, or type its path.", e::reset);
                    } else {
                        onOk.accept(path);
                        e.hide();
                    }
                })
                .fire();
        if (written.isPresent()) {
            final List<String> path = written.get();
            go(path.subList(0, path.size() - 1), path.get(path.size() - 1));
        } else {
            go(List.of(), null);
        }
    }

    // Asks what the schema allows at the steps given and shows it, selecting the step named once it is shown
    private void go(final List<String> steps, final String select) {
        this.steps = List.copyOf(steps);
        this.toSelect = select;
        level = null;
        filter = "";
        view.clearFilter();
        if (schema == null) {
            showUnread(NO_SCHEMA);
            return;
        }
        final DocRef asked = schema;
        final List<String> askedSteps = this.steps;
        restFactory
                .create(RESOURCE)
                .method(resource -> resource.targetSchemaChildren(asked.getUuid(), SchemaPaths.join(askedSteps)))
                .onSuccess(read -> {
                    if (!askedSteps.equals(this.steps)) {
                        return;
                    }
                    if (read == null) {
                        showUnread(UNREADABLE);
                    } else {
                        level = read;
                        show();
                    }
                })
                .onFailure(error -> showUnread(UNREADABLE))
                .owner(this)
                .taskMonitorFactory(taskMonitor())
                .exec();
    }

    private void showUnread(final String why) {
        view.setTrail(List.of());
        view.setEmptyMessage(why);
        view.setNodes(List.of());
    }

    private void show() {
        if (level == null) {
            return;
        }
        final List<String> trail = new ArrayList<>();
        trail.add(SchemaPaths.record(level.getRecords()));
        trail.addAll(steps);
        view.setTrail(trail);
        view.setEmptyMessage(NOTHING_HERE);
        view.setNodes(SchemaPaths.offered(level.getChildren(), kind, filter));
        if (toSelect != null) {
            view.select(toSelect);
        }
    }

    // A field that may end the path writes it; one that can't leaves the path as it was
    private void onSelect(final TargetSchemaNode node) {
        toSelect = node.step();
        if (SchemaPaths.canEnd(node, kind)) {
            view.setPath(path(node));
        }
    }

    // Opening a field goes into it where there is more inside; where there isn't, it is chosen
    private void onOpen(final TargetSchemaNode node) {
        if (node.isHolds()) {
            final List<String> next = new ArrayList<>(steps);
            next.add(node.step());
            go(next, null);
        } else if (SchemaPaths.canEnd(node, kind)) {
            view.setPath(path(node));
            ControllerDialog.pressAction(this, DialogAction.OK);
        }
    }

    private String path(final TargetSchemaNode node) {
        final List<String> path = new ArrayList<>(steps);
        path.add(node.step());
        return SchemaPaths.join(path);
    }
}
