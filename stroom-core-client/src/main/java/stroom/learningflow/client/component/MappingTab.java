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

import stroom.learningflow.shared.MappingPreview;
import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingTried;
import stroom.widget.button.client.Button;
import stroom.widget.button.client.ToolbarButton;
import stroom.widget.component.client.AriaPanel;
import stroom.widget.component.client.Component;
import stroom.widget.form.client.FormGroup;
import stroom.widget.selection.client.SelectionBox;
import stroom.widget.text.client.InlineLabel;
import stroom.widget.text.client.Label;

import com.google.gwt.core.client.GWT;
import com.google.gwt.event.dom.client.ClickEvent;
import com.google.gwt.event.dom.client.KeyCodes;
import com.google.gwt.event.dom.client.KeyDownEvent;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.FlowPanel;
import com.google.gwt.user.client.ui.Widget;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/// A Smart Pipeline's **Mapping** tab, for a person reviewing a translation learned as a mapping: which of its
/// Smart Pipeline elements, where it has more than one, and which translation, a draft awaiting review or the
/// one in use; for a draft, a bar to approve it or send it back; then the stream it learned from, a record at a
/// time, in three panes: the record ([SourcePane]), the mapping with what the record read from it
/// ([MappingPane]), and what the record became ([EventPane]). Where there is nothing to show, a sentence says
/// why. [MappingTabController] fills it.
///
/// After the stream's records come records the server suggests, each a copy of one with a value changed to one
/// the sample didn't hold, shown with dashed chips; and any record's values can be changed to try others
/// (**Change values**), each change run through the translation on the server.
///
/// Selecting a part in any pane (a field, a value, a row, a kind, a slot or a line of the event) marks everything
/// linked to it on the record shown ([MappingTrace]) and dims the rest, and the trace bar says what it reads, what
/// reads it, what it is on this record and how many records use it ([TraceWords]). Hovering previews the same
/// while nothing is selected. Choosing it again, Clear or Esc clears it; it is kept from record to record.
public class MappingTab extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);
    /// What the trace bar says while nothing is selected.
    private static final String HINT = "Select anything in a pane to see what it reads and what reads it, across "
                                       + "all three panes. Esc clears it.";
    /// What it says where the stylesheet was changed by hand, so that nothing is linked.
    private static final String UNLINKED = "This translation's stylesheet was changed by hand, so its mapping no "
                                           + "longer describes what runs and nothing is linked.";

    @UiField
    FormGroup elementGroup;
    @UiField
    SelectionBox<PipelineAiElement> element;
    @UiField
    FormGroup translationGroup;
    @UiField
    SelectionBox<MappingChoice> translation;
    @UiField
    AriaPanel draftBar;
    @UiField
    Label draftText;
    @UiField
    Button sendBack;
    @UiField
    Button approve;
    @UiField
    Label nothing;
    @UiField
    FlowPanel content;
    @UiField
    ToolbarButton previous;
    @UiField
    ToolbarButton next;
    @UiField
    Label position;
    @UiField
    Button stepThrough;
    @UiField
    Button changeValues;
    @UiField
    Label tryStatus;
    @UiField
    AriaPanel chips;
    @UiField
    Label stepStatus;
    @UiField
    Label traceHint;
    @UiField
    AriaPanel traceDetail;
    @UiField
    Label traceTitle;
    @UiField
    Label traceLinks;
    @UiField
    Label traceRecord;
    @UiField
    Label traceUses;
    @UiField
    Button traceNext;
    @UiField
    Button traceClear;
    @UiField
    SourcePane source;
    @UiField
    MappingPane mapping;
    @UiField
    EventPane event;
    @UiField
    ReviewChecklistPane checklist;

    private Consumer<PipelineAiElement> onElement = chosen -> {
    };
    private Consumer<MappingChoice> onTranslation = chosen -> {
    };
    private Consumer<DraftAction> onAction = action -> {
    };
    private MappingPreview preview;
    private int index;
    /// What reads what in the mapping shown.
    private MappingTrace trace = new MappingTrace(List.of());
    /// The key of the part selected, kept from record to record; null for none.
    private String selected;
    /// The key of the part the pointer is over, previewed while nothing is selected; null for none.
    private String hovered;
    /// The place among the records shown of the next record that uses the part selected; -1 for none.
    private int nextUsing = -1;
    private Consumer<Boolean> onStepping = start -> {
    };
    /// The steps of the record shown, while it is stepped through or once it has been.
    private List<StepThrough.Step> steps = List.of();
    /// Whether the record shown is being stepped through.
    private boolean stepping;
    /// The key of the part the step shown is about, while stepping; null for none.
    private String stepKey;
    /// Whether parts can be selected and linked: not where the stylesheet was changed by hand.
    private boolean linking = true;
    /// One chip per record shown, in the same order.
    private final List<AriaPanel> chipList = new ArrayList<>();
    private BiConsumer<MappingPreviewRecord, List<MappingPreviewField>> onTry = (base, changes) -> {
    };
    /// Whether the values of the record shown are being changed.
    private boolean editing;
    /// What the record shown became with its values changed; null while it is shown as it is.
    private MappingPreviewRecord tried;

    /// Makes the tab, empty.
    public MappingTab() {
        initWidget(BINDER.createAndBindUi(this));
        traceHint.setText(HINT);
        element.setOnChange(chosen -> onElement.accept(chosen));
        translation.setOnChange(chosen -> onTranslation.accept(chosen));
        approve.setOnClick(() -> onAction.accept(DraftAction.APPROVE));
        sendBack.setOnClick(() -> onAction.accept(DraftAction.SEND_BACK));
        previous.setOnClick(() -> showRecord(index - 1));
        next.setOnClick(() -> showRecord(index + 1));
        traceNext.setOnClick(() -> showRecord(nextUsing));
        stepThrough.setOnClick(() -> onStepping.accept(!stepping));
        changeValues.setOnClick(() -> {
            if (editing) {
                stopEditing();
                showCurrent();
            } else {
                startEditing();
            }
        });
        source.setOnEdit(values -> {
            if (editing && preview != null) {
                final MappingPreviewRecord base = preview.getRecords().get(index);
                final List<MappingPreviewField> changes = TriedRecords.changes(base, values);
                if (changes.isEmpty() && tried != null) {
                    tried = null;
                    tryStatus.setVisible(false);
                    showCurrent();
                }
                onTry.accept(base, changes);
            }
        });
        traceClear.setOnClick(() -> select(null));
        source.setOnSelect(this::toggle);
        mapping.setOnSelect(this::toggle);
        event.setOnSelect(this::toggle);
        checklist.setOnShow(this::showPart);
        source.setOnHover(this::hover);
        mapping.setOnHover(this::hover);
        event.setOnHover(this::hover);
        getWidget().addDomHandler(keyDown -> {
            if (keyDown.getNativeKeyCode() == KeyCodes.KEY_ESCAPE && selected != null) {
                keyDown.preventDefault();
                select(null);
            }
        }, KeyDownEvent.getType());
    }

    /// @param onElement Called with the element chosen.
    public void setOnElement(final Consumer<PipelineAiElement> onElement) {
        this.onElement = onElement;
    }

    /// @param onTranslation Called with the translation chosen.
    public void setOnTranslation(final Consumer<MappingChoice> onTranslation) {
        this.onTranslation = onTranslation;
    }

    /// @param onStepping Called with true when a person asks to step through the record shown, and with false
    ///                   when they stop it or show another record, so that whatever times the steps stops.
    public void setOnStepping(final Consumer<Boolean> onStepping) {
        this.onStepping = onStepping;
    }

    /// @param onTry Called with the record shown and the values changed in it, each time they change, to run it
    ///              through the translation; with no values where none differs from the record's, or values are
    ///              no longer being changed, so that nothing need be run.
    public void setOnTry(final BiConsumer<MappingPreviewRecord, List<MappingPreviewField>> onTry) {
        this.onTry = onTry;
    }

    /// Shows what the record shown became with its values changed.
    ///
    /// @param base   The record the values were changed in; ignored unless it is still the one shown, with its
    ///               values being changed.
    /// @param result What it became, or why it couldn't be run.
    public void showTried(final MappingPreviewRecord base, final MappingTried result) {
        if (!editing || preview == null || base != preview.getRecords().get(index)) {
            return;
        }
        if (result.getRefusal() != null) {
            tryStatus.setText("These values couldn't be tried: " + result.getRefusal());
            tryStatus.setVisible(true);
            return;
        }
        tryStatus.setVisible(false);
        tried = TriedRecords.of(base, result.getRecord());
        showCurrent();
    }

    /// Starts stepping through the record shown, from before its first step.
    ///
    /// @return How many steps there are.
    public int beginSteps() {
        if (preview == null) {
            return 0;
        }
        steps = StepThrough.of(preview.getView(), current());
        stepping = true;
        stepThrough.setText("Stop");
        stepStatus.setVisible(true);
        return steps.size();
    }

    /// Shows one step of the record being stepped through: marks the part it is about, says what it found, and
    /// shows the event as it has been written so far.
    ///
    /// @param step The step, from 0.
    public void showStep(final int step) {
        if (!stepping || step < 0 || step >= steps.size()) {
            return;
        }
        final StepThrough.Step shown = steps.get(step);
        stepKey = shown.key();
        stepStatus.setText("Step " + (step + 1) + " of " + steps.size() + ": " + shown.words());
        final boolean writesAnEvent = steps.stream().anyMatch(any -> any.written() != null);
        event.reveal(shown.written() != null
                ? shown.written()
                : (writesAnEvent
                        ? Set.of()
                        : null));
        mark();
    }

    /// Shows every step of the record at once, for someone who prefers reduced motion.
    public void showAllSteps() {
        if (preview == null) {
            return;
        }
        steps = StepThrough.of(preview.getView(), current());
        final List<String> words = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            words.add((i + 1) + ". " + steps.get(i).words());
        }
        stepStatus.setText(String.join("\n", words));
        stepStatus.setVisible(true);
    }

    /// Stops stepping through the record, leaving the last step's words, and shows the whole record again.
    public void endSteps() {
        if (!stepping) {
            return;
        }
        stepping = false;
        stepKey = null;
        stepThrough.setText("Step through this record");
        event.reveal(null);
        mark();
    }

    /// @param onAction Called with what is to be done to the draft shown.
    public void setOnAction(final Consumer<DraftAction> onAction) {
        this.onAction = onAction;
    }

    /// Lists the pipeline's Smart Pipeline elements, offering the choice only where there is more than one.
    ///
    /// @param elements The elements.
    /// @param chosen   The one chosen.
    public void setElements(final List<PipelineAiElement> elements, final PipelineAiElement chosen) {
        element.clear();
        element.addItems(elements);
        element.setValue(chosen);
        elementGroup.setVisible(elements.size() > 1);
    }

    /// Lists the translations the chosen element offers.
    ///
    /// @param choices The translations, drafts first.
    /// @param chosen  The one chosen; null where there are none.
    public void setTranslations(final List<MappingChoice> choices, final MappingChoice chosen) {
        translation.clear();
        translation.addItems(choices);
        translation.setValue(chosen);
        translationGroup.setVisible(!choices.isEmpty());
    }

    /// Shows the bar for a draft, saying what it is; or hides it.
    ///
    /// @param text What the draft is, e.g. which run wrote it and when; null hides the bar.
    public void setDraft(final String text) {
        draftBar.setVisible(text != null);
        draftText.setText(text == null
                ? ""
                : text);
    }

    /// Says why there is nothing to show, in place of the panes.
    ///
    /// @param why The reason.
    public void showNothing(final String why) {
        preview = null;
        nothing.setText(why);
        nothing.setVisible(true);
        content.setVisible(false);
    }

    /// Shows a translation's preview, from its first record.
    ///
    /// @param shown The preview; one refused shows its refusal in place of the panes.
    public void showPreview(final MappingPreview shown) {
        if (shown.getRefusal() != null) {
            showNothing(shown.getRefusal());
            return;
        }
        if (shown.getRecords().isEmpty()) {
            showNothing("The stream it learned from holds no records to show.");
            return;
        }
        stopStepping();
        stopEditing();
        preview = shown;
        linking = !shown.getView().isEditedByHand();
        trace = new MappingTrace(linking
                ? shown.getEdges()
                : List.of());
        traceHint.setText(linking
                ? HINT
                : UNLINKED);
        chips(shown.getRecords());
        selected = null;
        hovered = null;
        nothing.setVisible(false);
        content.setVisible(true);
        mapping.setMapping(shown.getView());
        // A mapping that no longer describes what runs has nothing to check
        checklist.setItems(linking
                ? ReviewChecklist.of(shown)
                : List.of());
        checklist.setVisible(linking);
        showRecord(0);
    }

    /// @return The items of the review checklist not ticked, in order.
    public List<ReviewChecklist.Item> getUnticked() {
        return checklist.getUnticked();
    }

    /// @return How many items the review checklist has.
    public int getChecklistSize() {
        return checklist.getSize();
    }

    @Override
    protected void onReadOnlyChange(final boolean readOnly) {
        approve.setEnabled(!readOnly);
        sendBack.setEnabled(!readOnly);
    }

    private void showRecord(final int wanted) {
        if (preview == null || wanted < 0 || wanted >= preview.getRecords().size()) {
            return;
        }
        stopStepping();
        stopEditing();
        stepStatus.setVisible(false);
        index = wanted;
        for (int i = 0; i < chipList.size(); i++) {
            final AriaPanel chip = chipList.get(i);
            final boolean current = i == index;
            chip.setStyleName("mapping-tab__chip--current", current);
            chip.setTabIndex(current
                    ? 0
                    : -1);
            chip.setAriaCurrent(current
                    ? "true"
                    : null);
        }
        final MappingPreviewRecord record = preview.getRecords().get(index);
        final int fromStream = (int) preview.getRecords().stream()
                .filter(any -> any.getSuggestion() == null)
                .count();
        position.setText(record.getSuggestion() == null
                ? MappingWords.position(index, fromStream, preview.getTotal(), record.getNumber())
                : MappingWords.suggested(record));
        previous.setEnabled(index > 0);
        next.setEnabled(index < preview.getRecords().size() - 1);
        showCurrent();
    }

    // Shows the record shown, or what it became with its values changed, in the three panes
    private void showCurrent() {
        final MappingPreviewRecord record = current();
        source.setRecord(record);
        mapping.setRecord(record);
        event.setRecord(record);
        mark();
        describe();
    }

    // The record shown, or what it became with its values changed
    private MappingPreviewRecord current() {
        return tried != null
                ? tried
                : preview.getRecords().get(index);
    }

    // Shows a text box for each of the record's values, to change them
    private void startEditing() {
        if (preview == null) {
            return;
        }
        stopStepping();
        editing = true;
        changeValues.setText("Put the values back");
        source.edit(preview.getRecords().get(index).getFields());
    }

    // Puts the record's values back as they were, telling whoever runs them that nothing need be
    private void stopEditing() {
        if (!editing) {
            return;
        }
        editing = false;
        tried = null;
        changeValues.setText("Change values");
        tryStatus.setVisible(false);
        source.edit(null);
        onTry.accept(null, List.of());
    }

    // Stops any stepping through, telling whoever times the steps
    private void stopStepping() {
        if (stepping) {
            endSteps();
            onStepping.accept(false);
        }
    }

    // One chip per record, saying what it became, which shows the record when chosen. Only the current chip is
    // reached with Tab; the arrow keys move between them
    private void chips(final List<MappingPreviewRecord> records) {
        chips.clear();
        chipList.clear();
        for (int i = 0; i < records.size(); i++) {
            final int at = i;
            final MappingPreviewRecord record = records.get(i);
            final AriaPanel chip = new AriaPanel();
            chip.setStyleName("mapping-tab__chip");
            chip.addStyleName(switch (record.getOutcome()) {
                case EVENT -> "mapping-tab__chip--event";
                case HELD -> "mapping-tab__chip--held";
                case SKIPPED -> "mapping-tab__chip--skipped";
            });
            if (record.getSuggestion() != null) {
                chip.addStyleName("mapping-tab__chip--suggested");
            }
            chip.setRole("button");
            chip.setTabIndex(-1);
            final String label = MappingWords.chip(record);
            chip.setAriaLabel(label);
            chip.setTitle(label);
            chip.add(new InlineLabel(MappingWords.chipText(record)));
            chip.addDomHandler(click -> showRecord(at), ClickEvent.getType());
            chip.addDomHandler(key -> {
                final int code = key.getNativeKeyCode();
                final int to = code == KeyCodes.KEY_LEFT
                        ? at - 1
                        : (code == KeyCodes.KEY_RIGHT
                                ? at + 1
                                : at);
                if (code == KeyCodes.KEY_ENTER || code == KeyCodes.KEY_SPACE || to != at) {
                    key.preventDefault();
                    showRecord(to);
                    if (index >= 0 && index < chipList.size()) {
                        chipList.get(index).getElement().focus();
                    }
                }
            }, KeyDownEvent.getType());
            chips.add(chip);
            chipList.add(chip);
        }
    }

    // Shows the part a checklist item is about: selects it, on a record that uses it
    private void showPart(final String key) {
        if (preview == null) {
            return;
        }
        if (!MappingTrace.usedBy(key, current())) {
            final int at = nextUsing(key);
            if (at >= 0) {
                showRecord(at);
            }
        }
        select(key);
    }

    // Selects a part, or clears the selection when the part selected is chosen again
    private void toggle(final String key) {
        if (!linking) {
            return;
        }
        select(key == null || key.equals(selected)
                ? null
                : key);
    }

    private void select(final String key) {
        selected = key;
        mark();
        describe();
    }

    private void hover(final String key) {
        if (!linking) {
            return;
        }
        hovered = key;
        if (selected == null) {
            mark();
        }
    }

    // Marks the part selected, or else the part hovered over, and everything linked to it on the record shown,
    // and dims the rest
    private void mark() {
        if (preview == null) {
            return;
        }
        final String marked = stepping
                ? stepKey
                : selected;
        final String shown = stepping || selected != null
                ? marked
                : hovered;
        final Set<String> linked = shown == null
                ? Set.of()
                : trace.lineage(shown, current());
        // A part hovered over is previewed as linked, not selected, since nothing is selected
        source.mark(marked, linked);
        mapping.mark(marked, linked);
        event.mark(marked, linked);
        getWidget().setStyleName("mapping-tab--tracing", shown != null);
    }

    // Says in the trace bar what the part selected is, what it reads and what reads it
    private void describe() {
        traceHint.setVisible(selected == null);
        traceDetail.setVisible(selected != null);
        nextUsing = -1;
        if (selected == null || preview == null) {
            return;
        }
        final MappingPreviewRecord record = current();
        traceTitle.setText(TraceWords.title(selected));
        traceLinks.setText(TraceWords.links(selected, trace.sources(selected), trace.readers(selected)));
        traceRecord.setText(TraceWords.onRecord(selected, record));
        final String uses = TraceWords.uses(selected, preview.getUses(), preview.getTotal());
        traceUses.setText(uses);
        traceUses.setVisible(!uses.isEmpty());
        nextUsing = nextUsing(selected);
        traceNext.setVisible(nextUsing >= 0);
        if (nextUsing >= 0) {
            traceNext.setText(TraceWords.next(preview.getRecords().get(nextUsing).getNumber()));
        }
    }

    // The next record shown after this one, going round, that uses a part, where some records don't
    private int nextUsing(final String key) {
        final List<MappingPreviewRecord> records = preview.getRecords();
        if (records.stream().allMatch(record -> MappingTrace.usedBy(key, record))) {
            return -1;
        }
        for (int step = 1; step < records.size(); step++) {
            final int at = (index + step) % records.size();
            if (MappingTrace.usedBy(key, records.get(at))) {
                return at;
            }
        }
        return -1;
    }

    // --------------------------------------------------------------------------------


    /// What a person can do to the draft shown.
    public enum DraftAction {
        /// Approve it and put it to use.
        APPROVE,
        /// Send it back to be learned again, with notes.
        SEND_BACK
    }


    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, MappingTab> {

    }
}
