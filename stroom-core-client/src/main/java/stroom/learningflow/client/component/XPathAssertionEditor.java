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

import stroom.util.shared.NullSafe;
import stroom.widget.button.client.Button;
import stroom.widget.component.client.Component;
import stroom.widget.form.client.FormGroup;
import stroom.widget.form.client.TextBox;
import stroom.widget.selection.client.SelectionBox;
import stroom.widget.tickbox.client.TickBox;

import com.google.gwt.core.client.GWT;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.FlowPanel;
import com.google.gwt.user.client.ui.Widget;

/// The content of the dialog that adds or edits one of the business rules scorer's assertions: its name, then
/// the rule built from fields (the records it applies to, the field it checks, what the field must do and the
/// value it is compared with), each path with a button to choose it from the target schema; or, where
/// "Write the XPath myself" is ticked, the XPath typed. The XPath the fields build is shown as they change.
/// [XPathAssertionEditorController] shows it, builds the XPath and validates what is entered.
public class XPathAssertionEditor extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);

    @UiField
    TextBox name;
    @UiField
    FlowPanel builder;
    @UiField
    TextBox when;
    @UiField
    Button chooseWhen;
    @UiField
    TextBox field;
    @UiField
    Button chooseField;
    @UiField
    SelectionBox<RuleTest> test;
    @UiField
    FormGroup valueGroup;
    @UiField
    TextBox value;
    @UiField
    TickBox writing;
    @UiField
    TextBox xpath;

    private Runnable onBuilderChange = () -> {
    };
    private Runnable onWritingChange = () -> {
    };
    private Runnable onChooseWhen = () -> {
    };
    private Runnable onChooseField = () -> {
    };

    /// Makes an empty editor, building a rule.
    public XPathAssertionEditor() {
        initWidget(BINDER.createAndBindUi(this));
        test.addItems(RuleTest.values());
        test.setValue(RuleTest.HAS_TEXT);
        for (final TextBox box : new TextBox[]{when, field, value}) {
            box.addKeyUpHandler(event -> builderChanged());
            box.addValueChangeHandler(event -> builderChanged());
        }
        test.setOnChange(chosen -> builderChanged());
        writing.setOnChange(ticked -> {
            showWriting();
            onWritingChange.run();
        });
        chooseWhen.setOnClick(() -> {
            if (!isReadOnly()) {
                onChooseWhen.run();
            }
        });
        chooseField.setOnClick(() -> {
            if (!isReadOnly()) {
                onChooseField.run();
            }
        });
        showWriting();
    }

    /// @return The name exactly as typed.
    public String getName() {
        return name.getValue();
    }

    /// @param value The assertion's name.
    public void setName(final String value) {
        name.setValue(value);
    }

    /// @return The XPath, as built or typed.
    public String getXpath() {
        return xpath.getValue();
    }

    /// @param value The assertion's XPath.
    public void setXpath(final String value) {
        xpath.setValue(value);
    }

    /// @return The rule the fields build, the paths and value exactly as typed or chosen.
    public BuiltRule getBuilt() {
        return new BuiltRule(when.getValue(), field.getValue(), test.getValue(), value.getValue());
    }

    /// @param rule The rule to show in the fields.
    public void setBuilt(final BuiltRule rule) {
        when.setValue(NullSafe.string(rule.when()));
        field.setValue(NullSafe.string(rule.field()));
        test.setValue(rule.test());
        value.setValue(NullSafe.string(rule.value()));
        showValue();
    }

    /// @param path The path a record must have for the rule to apply to it, e.g. as chosen.
    public void setWhen(final String path) {
        when.setValue(path);
        builderChanged();
    }

    /// @param path The path of the field the rule checks, e.g. as chosen.
    public void setField(final String path) {
        field.setValue(path);
        builderChanged();
    }

    /// @return Whether the XPath is written by hand rather than built.
    public boolean isWriting() {
        return writing.getValue();
    }

    /// @param value Whether the XPath is written by hand rather than built.
    public void setWriting(final boolean value) {
        writing.setValue(value);
        showWriting();
    }

    /// @param onBuilderChange Run when a field the rule is built from changes.
    public void setOnBuilderChange(final Runnable onBuilderChange) {
        this.onBuilderChange = onBuilderChange;
    }

    /// @param onWritingChange Run when "Write the XPath myself" is ticked or unticked.
    public void setOnWritingChange(final Runnable onWritingChange) {
        this.onWritingChange = onWritingChange;
    }

    /// @param onChooseWhen Run when Choose is pressed beside the records the rule applies to (never when
    ///                     read-only).
    public void setOnChooseWhen(final Runnable onChooseWhen) {
        this.onChooseWhen = onChooseWhen;
    }

    /// @param onChooseField Run when Choose is pressed beside the field (never when read-only).
    public void setOnChooseField(final Runnable onChooseField) {
        this.onChooseField = onChooseField;
    }

    /// Puts the keyboard focus in the first field, the name.
    public void focus() {
        name.setFocus(true);
    }

    @Override
    protected void onReadOnlyChange(final boolean readOnly) {
        name.setReadOnly(readOnly);
        when.setReadOnly(readOnly);
        field.setReadOnly(readOnly);
        test.setReadOnly(readOnly);
        value.setReadOnly(readOnly);
        chooseWhen.setEnabled(!readOnly);
        chooseField.setEnabled(!readOnly);
        writing.setReadOnly(readOnly);
        showWriting();
    }

    private void builderChanged() {
        showValue();
        onBuilderChange.run();
    }

    private void showValue() {
        valueGroup.setVisible(test.getValue() != null && test.getValue().takesValue());
    }

    // The fields build the rule unless it is written by hand, when they are hidden and the XPath is typed
    private void showWriting() {
        builder.setVisible(!writing.getValue());
        xpath.setReadOnly(isReadOnly() || !writing.getValue());
    }


    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, XPathAssertionEditor> {

    }
}
