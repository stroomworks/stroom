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
import stroom.learningflow.shared.XPathAssertion;
import stroom.util.shared.NullSafe;
import stroom.widget.component.client.Contexts;
import stroom.widget.component.client.Controller;
import stroom.widget.component.client.ControllerDialog;
import stroom.widget.component.client.HasControllerNode;
import stroom.widget.popup.client.PopupSize;
import stroom.widget.popup.client.PopupType;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.web.bindery.event.shared.EventBus;

import java.util.Optional;
import java.util.function.Consumer;

/// Shows a dialog ([XPathAssertionEditor]) to add or edit one of the business rules scorer's assertions.
///
/// A rule is built from fields ([BuiltRule]), each path chosen from the Learning Flow's target schema with
/// the path picker ([SchemaPathPickerController]), so that nobody has to write XPath; the XPath it is stored as
/// is shown as it is built. An assertion whose XPath the fields built opens in them again; any other opens
/// with "Write the XPath myself" ticked, its XPath as it was. A built rule needs a field, and a value where its
/// test takes one; a rule written by hand needs an XPath. A built rule left without a name is named by its
/// own words. The name and XPath are trimmed of surrounding whitespace.
public class XPathAssertionEditorController extends Controller {

    private final XPathAssertionEditor view;
    private final Provider<SchemaPathPickerController> pickerProvider;
    private DocRef targetSchema;

    /// Made by GIN.
    ///
    /// @param eventBus       The application's event bus.
    /// @param view           The dialog's content.
    /// @param pickerProvider Makes the dialog that chooses a path from the target schema.
    @Inject
    public XPathAssertionEditorController(final EventBus eventBus,
                                          final XPathAssertionEditor view,
                                          final Provider<SchemaPathPickerController> pickerProvider) {
        super(eventBus);
        this.view = view;
        this.pickerProvider = pickerProvider;
        initWidget(view);
        watch(Contexts.READ_ONLY, view::setReadOnly);
        view.setOnBuilderChange(this::build);
        view.setOnWritingChange(() -> {
            if (!view.isWriting()) {
                BuiltRule.parse(view.getXpath()).ifPresent(view::setBuilt);
                build();
            }
        });
        view.setOnChooseWhen(() -> pickerProvider.get().pick(this, targetSchema, view.getBuilt().when(),
                SchemaPathKind.ANY, view::setWhen));
        view.setOnChooseField(() -> pickerProvider.get().pick(this, targetSchema, view.getBuilt().field(),
                SchemaPathKind.TEXT, view::setField));
    }

    /// Shows the editor as a dialog, owned by `opener` until it is closed. On OK, if the rule is complete the
    /// assertion is passed to `onOk`; otherwise an error says what is missing and the dialog stays open.
    ///
    /// @param opener       The controller that opens the dialog and owns it while it is shown.
    /// @param assertion    The assertion to edit, or a new, empty one.
    /// @param targetSchema The Learning Flow's target schema, which a rule's paths are chosen from; null where
    ///                     it has none, when they are typed.
    /// @param onOk         Called with the edited assertion when OK is pressed and the input is valid.
    public void edit(final HasControllerNode opener,
                     final XPathAssertion assertion,
                     final DocRef targetSchema,
                     final Consumer<XPathAssertion> onOk) {
        this.targetSchema = targetSchema;
        view.setName(assertion.getName());
        read(assertion.getXpath());
        ControllerDialog.showOnce(opener, this)
                .popupType(PopupType.OK_CANCEL_DIALOG)
                .popupSize(PopupSize.resizableX(700))
                .caption("Assertion")
                .onShow(e -> view.focus())
                .onHideRequest(e -> {
                    if (!e.isOk()) {
                        e.hide();
                        return;
                    }
                    final String missing = missing();
                    if (missing != null) {
                        AlertEvent.fireError(this, missing, e::reset);
                    } else {
                        onOk.accept(write());
                        e.hide();
                    }
                })
                .fire();
    }

    // A new assertion, or one whose XPath the fields built, is built; any other is written by hand
    private void read(final String xpath) {
        final Optional<BuiltRule> built = BuiltRule.parse(xpath);
        if (NullSafe.isBlankString(xpath) || built.isPresent()) {
            view.setBuilt(built.orElse(new BuiltRule("", "", RuleTest.HAS_TEXT, "")));
            view.setWriting(false);
            build();
        } else {
            view.setWriting(true);
            view.setXpath(xpath);
        }
    }

    // Shows the XPath the fields build, or none until a field is chosen
    private void build() {
        if (!view.isWriting()) {
            final BuiltRule rule = view.getBuilt();
            view.setXpath(NullSafe.isBlankString(rule.field())
                    ? ""
                    : trimmed(rule).xpath());
        }
    }

    // Says what the rule still needs, or null where it is complete
    private String missing() {
        if (view.isWriting()) {
            return NullSafe.isBlankString(view.getXpath())
                    ? "An assertion needs an XPath."
                    : null;
        }
        final BuiltRule rule = view.getBuilt();
        if (NullSafe.isBlankString(rule.field())) {
            return "Choose the field the rule checks.";
        }
        if (rule.test() == RuleTest.MATCHES && NullSafe.isBlankString(rule.value())) {
            return "Give the pattern the field must match.";
        }
        return null;
    }

    private XPathAssertion write() {
        final String name = NullSafe.trim(view.getName());
        if (view.isWriting()) {
            return new XPathAssertion(name, NullSafe.trim(view.getXpath()));
        }
        final BuiltRule rule = trimmed(view.getBuilt());
        return new XPathAssertion(name.isEmpty()
                ? rule.describe()
                : name, rule.xpath());
    }

    // The paths without surrounding space; the value as typed, since its spaces may matter
    private static BuiltRule trimmed(final BuiltRule rule) {
        return new BuiltRule(NullSafe.trim(rule.when()), NullSafe.trim(rule.field()), rule.test(), rule.value());
    }
}
