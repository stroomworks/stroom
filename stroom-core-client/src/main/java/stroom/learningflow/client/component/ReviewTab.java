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

import stroom.cell.tickbox.client.TickBoxState;
import stroom.learningflow.shared.RecordFilter;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.learningflow.shared.ReviseRequest;
import stroom.util.client.DataGridUtil;
import stroom.util.shared.NullSafe;
import stroom.util.shared.PageRequest;
import stroom.widget.button.client.Button;
import stroom.widget.component.client.AriaPanel;
import stroom.widget.component.client.Component;
import stroom.widget.datagrid.client.ColumnSizeConstants;
import stroom.widget.datagrid.client.DataGrid;
import stroom.widget.datagrid.client.PagerPanel;
import stroom.widget.form.client.TextArea;
import stroom.widget.selection.client.SelectionBox;
import stroom.widget.task.client.TaskMonitorFactory;
import stroom.widget.text.client.Label;
import stroom.widget.util.client.MultiSelectionModelImpl;

import com.google.gwt.core.client.GWT;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.cellview.client.Column;
import com.google.gwt.user.client.ui.FlowPanel;
import com.google.gwt.user.client.ui.Widget;
import com.google.gwt.view.client.AbstractDataProvider;
import com.google.gwt.view.client.Range;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/// A Smart Pipeline's **Review** tab, for a person reading what a translation wrote, record by record: which of
/// the pipeline's Smart Pipeline elements, where it has more than one; which translation (the draft awaiting
/// review, or the translation in use) and which stream; and which records to list. Then the stream's records, a
/// page at a time, each as it arrived beside what the translation made of it, with a tick to mark it translated
/// wrongly; below them the selected record in full; and a **Note to the AI**, sent with the records marked to
/// have the translation revised. Where nothing can be shown, a sentence says why. [ReviewTabController] fills it.
public class ReviewTab extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);

    @UiField
    FlowPanel elementChooser;
    @UiField
    SelectionBox<PipelineAiElement> element;
    @UiField
    FlowPanel translationChooser;
    @UiField
    SelectionBox<ReviewTranslation> translation;
    @UiField
    FlowPanel streamChooser;
    @UiField
    SelectionBox<ReviewStream> stream;
    @UiField
    FlowPanel filterChooser;
    @UiField
    SelectionBox<RecordFilter> filter;
    @UiField
    Label nothing;
    @UiField
    FlowPanel content;
    @UiField
    Label summary;
    @UiField
    PagerPanel pager;
    @UiField
    DataGrid<ReviewedRecord> records;
    @UiField
    AriaPanel record;
    @UiField
    FlowPanel noteBox;
    @UiField
    TextArea note;
    @UiField
    Label marked;
    @UiField
    Button send;

    private final MultiSelectionModelImpl<ReviewedRecord> selectionModel;
    private Consumer<PipelineAiElement> onElement = chosen -> {
    };
    private Consumer<ReviewTranslation> onTranslation = chosen -> {
    };
    private Consumer<ReviewStream> onStream = chosen -> {
    };
    private Consumer<RecordFilter> onFilter = chosen -> {
    };
    private BiConsumer<Integer, Boolean> onTick = (number, ticked) -> {
    };
    private Runnable onSend = () -> {
    };
    /// The numbers of the records marked as translated wrongly, kept across pages and filters.
    private Set<Integer> ticked = new TreeSet<>();
    /// Whether the translation shown is a draft awaiting review, which decides what sending is called.
    private boolean draft;

    /// Makes the tab, empty.
    public ReviewTab() {
        initWidget(BINDER.createAndBindUi(this));
        records.setKeyProvider(ReviewedRecord::getNumber);
        selectionModel = records.addDefaultSelectionModel(false);
        // The record selected is shown in full below the list
        selectionModel.setSelectFirst(true);
        selectionModel.addSelectionHandler(event -> showRecord(selectionModel.getSelected()));
        records.setEmptyMessage("No records");
        addColumns();
        translation.setDisplayValueFunction(ReviewWords::translation);
        stream.setDisplayValueFunction(ReviewWords::stream);
        filter.addItems(Arrays.asList(RecordFilter.values()));
        filter.setValue(RecordFilter.ALL);
        element.setOnChange(chosen -> onElement.accept(chosen));
        translation.setOnChange(chosen -> onTranslation.accept(chosen));
        stream.setOnChange(chosen -> onStream.accept(chosen));
        filter.setOnChange(chosen -> onFilter.accept(chosen));
        note.addValueChangeHandler(event -> showMarked());
        note.addKeyUpHandler(event -> showMarked());
        send.setOnClick(() -> onSend.run());
        showMarked();
    }

    /// The pipeline's Smart Pipeline elements: the choice of them is offered only where there is more than one.
    ///
    /// @param elements Its Smart Pipeline elements.
    /// @param chosen   The one shown.
    public void setElements(final List<PipelineAiElement> elements, final PipelineAiElement chosen) {
        element.clear();
        element.addItems(elements);
        element.setValue(chosen);
        elementChooser.setVisible(elements.size() > 1);
    }

    /// Shows the translations and streams that may be chosen, which are chosen, and how many records are listed.
    /// Where the page was refused, the reason is shown in place of the records, below whatever may still be
    /// chosen.
    ///
    /// @param page   The page the server returned.
    /// @param chosen The filter chosen.
    public void showChoices(final RecordReviewPage page, final RecordFilter chosen) {
        final List<ReviewTranslation> translations = NullSafe.list(page.getTranslations());
        translation.clear();
        translation.addItems(translations);
        translation.setValue(translations.stream()
                .filter(offered -> offered.getBindingUuid().equals(page.getBindingUuid()))
                .findFirst()
                .orElse(null));
        translationChooser.setVisible(!translations.isEmpty());
        final List<ReviewStream> streams = NullSafe.list(page.getStreams());
        stream.clear();
        stream.addItems(streams);
        stream.setValue(streams.stream()
                .filter(offered -> page.getStreamId() != null && offered.getStreamId() == page.getStreamId())
                .findFirst()
                .orElse(null));
        streamChooser.setVisible(!streams.isEmpty());
        filter.setValue(chosen);
        filterChooser.setVisible(page.getRefusal() == null);
        draft = translation.getValue() != null && translation.getValue().isDraft();
        if (page.getRefusal() != null) {
            showNothing(page.getRefusal());
            return;
        }
        nothing.setVisible(false);
        content.setVisible(true);
        summary.setText(ReviewWords.summary(page, chosen));
        showMarked();
    }

    /// Shows a message in place of the records, explaining why there is nothing to show, e.g. that the element
    /// has no translation yet.
    ///
    /// @param why The message.
    public void showNothing(final String why) {
        nothing.setText(why);
        nothing.setVisible(true);
        content.setVisible(false);
    }

    /// Shows which records are marked, and what sending them asks for.
    ///
    /// @param ticked The numbers of the records marked as translated wrongly.
    public void setTicked(final Collection<Integer> ticked) {
        this.ticked = new TreeSet<>(ticked);
        records.redraw();
        showMarked();
    }

    /// @param dataProvider Supplies the records, a page at a time.
    public void setDataProvider(final AbstractDataProvider<ReviewedRecord> dataProvider) {
        dataProvider.addDataDisplay(records);
    }

    /// @return The task monitor that shows the pager's refresh button as busy.
    public TaskMonitorFactory getTaskMonitor() {
        return pager;
    }

    /// Goes back to the first page, e.g. when another stream is chosen.
    public void showFirstPage() {
        records.setVisibleRange(new Range(0, PageRequest.DEFAULT_PAGE_LENGTH));
    }

    /// @return The note to the AI, as written.
    public String getNote() {
        return note.getValue();
    }

    /// Empties the note box, once its note has been sent.
    public void clearNote() {
        note.setValue("");
        showMarked();
    }

    /// @param onElement Called with the element the user chooses.
    public void setOnElement(final Consumer<PipelineAiElement> onElement) {
        this.onElement = onElement;
    }

    /// @param onTranslation Called with the translation the user chooses.
    public void setOnTranslation(final Consumer<ReviewTranslation> onTranslation) {
        this.onTranslation = onTranslation;
    }

    /// @param onStream Called with the stream the user chooses.
    public void setOnStream(final Consumer<ReviewStream> onStream) {
        this.onStream = onStream;
    }

    /// @param onFilter Called with the records the user chooses to list.
    public void setOnFilter(final Consumer<RecordFilter> onFilter) {
        this.onFilter = onFilter;
    }

    /// @param onTick Called with a record's number and whether it is now marked, when the user ticks it.
    public void setOnTick(final BiConsumer<Integer, Boolean> onTick) {
        this.onTick = onTick;
    }

    /// @param onSend Run when the user asks to send the note and the records marked.
    public void setOnSend(final Runnable onSend) {
        this.onSend = onSend;
    }

    @Override
    protected void onReadOnlyChange(final boolean readOnly) {
        // Nothing can be sent by someone who may not change the pipeline, so nothing can be marked either
        noteBox.setVisible(!readOnly);
        records.redraw();
    }

    // Says which records are marked, and enables sending them where there is something to send
    private void showMarked() {
        marked.setText(ReviewWords.marked(ticked));
        send.setText(ReviewWords.send(draft, ticked.size()));
        send.setEnabled(!isReadOnly()
                        && ticked.size() <= ReviseRequest.MOST_RECORDS
                        && (!ticked.isEmpty() || !NullSafe.isBlankString(note.getValue())));
    }

    // Shows a record in full: as it arrived beside what it became, and what the checks found
    private void showRecord(final ReviewedRecord selected) {
        record.clear();
        record.setVisible(selected != null);
        if (selected == null) {
            return;
        }
        final Label heading = new Label("Record " + selected.getNumber() + " · " + ReviewWords.checks(selected));
        heading.setStyleName("review-tab__record-head");
        record.add(heading);
        final FlowPanel pair = new FlowPanel();
        pair.setStyleName("review-tab__record-pair");
        pair.add(side(Boolean.TRUE.equals(selected.isAsReceived())
                ? "Input, as it arrived"
                : "Input, as the parser read it", selected.getInput()));
        pair.add(side("Output", selected.getOutcome() != null && selected.getOutcome().isTranslated()
                ? selected.getOutput()
                : ReviewWords.output(selected)));
        record.add(pair);
    }

    private static FlowPanel side(final String title, final String text) {
        final FlowPanel side = new FlowPanel();
        side.setStyleName("review-tab__record-side");
        final Label label = new Label(title);
        label.setStyleName("review-tab__record-title");
        side.add(label);
        final Label code = new Label(NullSafe.string(text));
        code.setStyleName("review-tab__code");
        side.add(code);
        return side;
    }

    private void addColumns() {
        final Column<ReviewedRecord, TickBoxState> tick = DataGridUtil.updatableTickBoxColumnBuilder(
                        TickBoxState.createTickBoxFunc((ReviewedRecord row) -> ticked.contains(row.getNumber())))
                .centerAligned()
                .enabledWhen(row -> !isReadOnly())
                .build();
        tick.setFieldUpdater((index, row, state) -> {
            if (!isReadOnly()) {
                onTick.accept(row.getNumber(), NullSafe.isTrue(state.toBoolean()));
            }
        });
        records.addColumn(tick,
                DataGridUtil.headingBuilder("Wrong")
                        .withToolTip("Tick each record it translated wrongly, to send it back with your note.")
                        .build(),
                ColumnSizeConstants.ENABLED_COL);
        records.addResizableColumn(
                DataGridUtil.textColumnBuilder((ReviewedRecord row) -> String.valueOf(row.getNumber()))
                        .rightAligned()
                        .build(),
                DataGridUtil.headingBuilder("#")
                        .withToolTip("Where the record sits in the stream, counting from 1.")
                        .rightAligned()
                        .build(),
                60);
        records.addResizableColumn(
                DataGridUtil.textColumnBuilder((ReviewedRecord row) -> NullSafe.string(row.getInput())).build(),
                DataGridUtil.headingBuilder("Input")
                        .withToolTip("The record as it arrived, or as the parser read it where it can't say where "
                                     + "the record began and ended.")
                        .build(),
                ColumnSizeConstants.BIG_COL);
        records.addResizableColumn(
                DataGridUtil.textColumnBuilder(ReviewWords::output).build(),
                DataGridUtil.headingBuilder("Output")
                        .withToolTip("What the translation made of the record. Select a row to see it in full.")
                        .build(),
                ColumnSizeConstants.BIG_COL);
        records.addResizableColumn(
                DataGridUtil.textColumnBuilder((ReviewedRecord row) -> ReviewWords.seen(row.getSeenByAi())).build(),
                DataGridUtil.headingBuilder("Seen by the AI")
                        .withToolTip("On the stream it learned from: whether the AI was shown the record, or held "
                                     + "it back to check the translation on.")
                        .build(),
                110);
        records.addAutoResizableColumn(
                DataGridUtil.textColumnBuilder(ReviewWords::checks).build(),
                DataGridUtil.headingBuilder("Checks")
                        .withToolTip("Whether what it became meets the Learning Flow's checks for a record.")
                        .build(),
                ColumnSizeConstants.MEDIUM_COL);
    }


    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, ReviewTab> {

    }
}
