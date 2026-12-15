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
import stroom.docref.DocRef;
import stroom.widget.component.client.Contexts;
import stroom.widget.component.client.Controller;
import stroom.widget.util.client.ListSelection;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.web.bindery.event.shared.EventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// Manages the extraction quality check's list of required fields ([RequiredFieldList]): each is chosen from
/// the Learning Flow's target schema with the path picker ([SchemaPathPickerController]) rather than typed,
/// and nothing can be changed while the document is read-only ([Contexts#READ_ONLY]). A field is listed once:
/// adding one already listed selects it.
///
/// The picker is not modal, so the list may change while a field is being changed. The field is therefore
/// looked up again when OK is pressed, and the change is dropped with a warning if it has been removed in the
/// meantime.
public class RequiredFieldListController extends Controller {

    private final Provider<SchemaPathPickerController> pickerProvider;
    private final List<String> fields = new ArrayList<>();
    private RequiredFieldList view;
    private DocRef targetSchema;
    private boolean readOnly = true;

    /// Made by GIN. Call [#attach(RequiredFieldList)] to give it the list to manage.
    ///
    /// @param eventBus       The application's event bus.
    /// @param pickerProvider Makes the dialog that chooses a field from the target schema.
    @Inject
    public RequiredFieldListController(final EventBus eventBus,
                                       final Provider<SchemaPathPickerController> pickerProvider) {
        super(eventBus);
        this.pickerProvider = pickerProvider;
    }

    /// Attaches this controller to a list, e.g. one declared in its owner's template. The list becomes this
    /// controller's widget.
    ///
    /// @param view The list.
    /// @return This controller, for its owner to keep.
    public RequiredFieldListController attach(final RequiredFieldList view) {
        this.view = Objects.requireNonNull(view, "view");
        initWidget(view);
        view.setOnAdd(this::onAdd);
        view.setOnEdit(this::onEdit);
        view.setOnRemove(this::onRemove);
        watch(Contexts.READ_ONLY, readOnly -> {
            this.readOnly = readOnly;
            view.setReadOnly(readOnly);
        });
        return this;
    }

    /// @param targetSchema The Learning Flow's target schema, which fields are chosen from; null where it has
    ///                     none, when they are typed.
    public void setTargetSchema(final DocRef targetSchema) {
        this.targetSchema = targetSchema;
    }

    /// Shows the given fields, with none selected.
    ///
    /// @param fields The fields' paths, or null for none.
    public void read(final List<String> fields) {
        this.fields.clear();
        if (fields != null) {
            fields.stream()
                    .filter(field -> !this.fields.contains(field))
                    .forEach(this.fields::add);
        }
        update();
        view.setSelected(null);
    }

    /// @return A copy of the fields' paths shown, in order.
    public List<String> write() {
        return new ArrayList<>(fields);
    }

    private void onAdd() {
        if (!readOnly) {
            pickerProvider.get().pick(this, targetSchema, null, SchemaPathKind.TEXT, field -> {
                if (!fields.contains(field)) {
                    fields.add(field);
                    update();
                }
                view.setSelected(field);
            });
        }
    }

    private void onEdit() {
        final String existing = view.getSelected();
        if (!readOnly && existing != null) {
            pickerProvider.get().pick(this, targetSchema, existing, SchemaPathKind.TEXT, field -> {
                final int index = fields.indexOf(existing);
                if (index < 0) {
                    AlertEvent.fireWarn(this,
                            "The field '" + existing + "' was removed while it was being changed, so the change "
                            + "is not kept.",
                            null);
                    return;
                }
                if (fields.contains(field)) {
                    fields.remove(index);
                } else {
                    fields.set(index, field);
                }
                update();
                view.setSelected(field);
            });
        }
    }

    private void onRemove() {
        final String selected = view.getSelected();
        if (!readOnly && selected != null) {
            final List<String> before = write();
            fields.remove(selected);
            update();
            view.setSelected(ListSelection.nextAfterRemove(before, List.of(selected), fields));
        }
    }

    private void update() {
        view.setData(write());
    }
}
