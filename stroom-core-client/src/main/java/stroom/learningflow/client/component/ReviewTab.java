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
import stroom.data.client.component.ItemNavigator;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.util.client.DataGridUtil;
import stroom.util.shared.NullSafe;
import stroom.widget.button.client.Button;
import stroom.widget.component.client.AriaPanel;
import stroom.widget.component.client.Component;
import stroom.widget.datagrid.client.ColumnSizeConstants;
import stroom.widget.datagrid.client.DataGrid;
import stroom.widget.datagrid.client.PagerPanel;
import stroom.widget.form.client.TextArea;
import stroom.widget.quickfilter.client.QuickFilter;
import stroom.widget.selection.client.SelectionBox;
import stroom.widget.task.client.TaskMonitorFactory;
import stroom.widget.text.client.Label;
import stroom.widget.util.client.MultiSelectionModelImpl;

import com.google.gwt.core.client.GWT;
import com.google.gwt.safehtml.shared.SafeHtml;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.cellview.client.Column;
import com.google.gwt.user.cellview.client.ColumnSortList;
import com.google.gwt.user.client.ui.FlowPanel;
import com.google.gwt.user.client.ui.Widget;
import com.google.gwt.view.client.ListDataProvider;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/// A Smart Pipeline's **Review** tab, for a person reading what a translation learned to do with a stream: which
/// of the pipeline's Smart Pipeline elements, where it has more than one; which translation (the draft awaiting
/// review, or the translation in use) and which stream. Then one row per mapping (every record the translation
/// turned into the same TypeId, schema action and outcome), filtered with Stroom's quick filter and sorted by
/// any column, with a tick to mark it wrong; below them the selected mapping's records, one at a time, as each
/// arrived beside what it became; and a **Note to the AI**, sent with examples of the mappings marked to have the
/// translation revised. Where nothing can be shown, a sentence says why. [ReviewTabController] fills it.
public class ReviewTab extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);

    @UiField
    FlowPanel choosers;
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
    Label nothing;
    @UiField
    FlowPanel content;
    @UiField
    QuickFilter quickFilter;
    @UiField
    Label summary;
    @UiField
    PagerPanel pager;
    @UiField
    DataGrid<ReviewedMapping> mappings;
    @UiField
    AriaPanel mapping;
    @UiField
    Label mappingName;
    @UiField
    ItemNavigator navigator;
    @UiField
    FlowPanel example;
    @UiField
    FlowPanel noteBox;
    @UiField
    TextArea note;
    @UiField
    Label marked;
    @UiField
    Button send;

    private final MultiSelectionModelImpl<ReviewedMapping> selectionModel;
    private final ListDataProvider<ReviewedMapping> dataProvider = new ListDataProvider<>();
    private Consumer<PipelineAiElement> onElement = chosen -> {
    };
    private Consumer<ReviewTranslation> onTranslation = chosen -> {
    };
    private Consumer<ReviewStream> onStream = chosen -> {
    };
    private Consumer<String> onFilter = text -> {
    };
    private Runnable onSort = () -> {
    };
    private Consumer<ReviewedMapping> onMapping = chosen -> {
    };
    private BiConsumer<ReviewedMapping, Boolean> onTick = (row, ticked) -> {
    };
    private Runnable onSend = () -> {
    };
    /// The mappings marked as wrong, by key, kept across sorting and filtering.
    private Map<String, ReviewedMapping> ticked = new LinkedHashMap<>();
    /// Whether the translation shown is a draft awaiting review, which decides what sending is called.
    private boolean draft;

    /// Makes the tab, empty.
    public ReviewTab() {
        initWidget(BINDER.createAndBindUi(this));
        mappings.setKeyProvider(ReviewedMapping::getKey);
        selectionModel = mappings.addDefaultSelectionModel(false);
        // The mapping selected has its records shown below the list
        selectionModel.addSelectionHandler(event -> onMapping.accept(selectionModel.getSelected()));
        mappings.setEmptyMessage("No mappings");
        mappings.addColumnSortHandler(event -> onSort.run());
        dataProvider.addDataDisplay(mappings);
        addColumns();
        translation.setDisplayValueFunction(ReviewWords::translation);
        stream.setDisplayValueFunction(ReviewWords::stream);
        element.setOnChange(chosen -> onElement.accept(chosen));
        translation.setOnChange(chosen -> onTranslation.accept(chosen));
        stream.setOnChange(chosen -> onStream.accept(chosen));
        quickFilter.setOnChange(text -> onFilter.accept(text));
        note.addValueChangeHandler(event -> showMarked());
        note.addKeyUpHandler(event -> showMarked());
        send.setOnClick(() -> onSend.run());
        mapping.setVisible(false);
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
        showChoosers();
    }

    /// Shows the translations and streams that may be chosen and which are chosen, and the mappings listed with
    /// the one the server showed the records of selected. A choice of one isn't offered. Where the page was
    /// refused, the reason is shown in place of the mappings, below whatever may still be chosen.
    ///
    /// @param page The page the server returned.
    public void showPage(final RecordReviewPage page) {
        final List<ReviewTranslation> translations = NullSafe.list(page.getTranslations());
        translation.clear();
        translation.addItems(translations);
        translation.setValue(translations.stream()
                .filter(offered -> offered.getBindingUuid().equals(page.getBindingUuid()))
                .findFirst()
                .orElse(null));
        translationChooser.setVisible(translations.size() > 1);
        final List<ReviewStream> streams = NullSafe.list(page.getStreams());
        stream.clear();
        stream.addItems(streams);
        stream.setValue(streams.stream()
                .filter(offered -> page.getStreamId() != null && offered.getStreamId() == page.getStreamId())
                .findFirst()
                .orElse(null));
        streamChooser.setVisible(streams.size() > 1);
        showChoosers();
        draft = translation.getValue() != null && translation.getValue().isDraft();
        if (page.getRefusal() != null) {
            showNothing(page.getRefusal());
            return;
        }
        nothing.setVisible(false);
        content.setVisible(true);
        quickFilter.setFilterError(page.getFilterError());
        summary.setText(ReviewWords.summary(page, !NullSafe.isBlankString(quickFilter.getText())));
        final String shownKey = page.getMappingKey();
        // Selected as the rows arrive, which fires one selection event the controller knows to ignore
        selectionModel.selectWhenShown(row -> row.getKey().equals(shownKey));
        dataProvider.setList(new ArrayList<>(NullSafe.list(page.getMappings())));
        showMarked();
    }

    /// Shows a page of the selected mapping's records: the mapping's name and the record, as it arrived beside
    /// what it became; or nothing where no mapping is listed.
    ///
    /// @param page The page the server returned.
    public void showExample(final RecordReviewPage page) {
        final ReviewedMapping shown = NullSafe.list(page.getMappings()).stream()
                .filter(row -> row.getKey().equals(page.getMappingKey()))
                .findFirst()
                .orElse(null);
        final List<ReviewedRecord> records = NullSafe.list(page.getRecords());
        mapping.setVisible(shown != null && !records.isEmpty());
        example.clear();
        if (shown == null || records.isEmpty()) {
            return;
        }
        mappingName.setText(ReviewWords.heading(shown));
        final ReviewedRecord record = records.get(0);
        final Label heading = new Label(ReviewWords.recordHeading(record));
        heading.setStyleName("review-tab__record-head");
        example.add(heading);
        final FlowPanel pair = new FlowPanel();
        pair.setStyleName("review-tab__record-pair");
        pair.add(side(Boolean.TRUE.equals(record.isAsReceived())
                ? "Input, as it arrived"
                : "Input, as the parser read it", record.getInput()));
        pair.add(side("Output", ReviewWords.output(record)));
        example.add(pair);
    }

    /// Shows a message in place of the mappings, explaining why there is nothing to show, e.g. that the element
    /// has no translation yet.
    ///
    /// @param why The message.
    public void showNothing(final String why) {
        nothing.setText(why);
        nothing.setVisible(true);
        content.setVisible(false);
    }

    /// Shows which mappings are marked, and what sending them asks for.
    ///
    /// @param ticked The mappings marked as wrong, by key.
    public void setTicked(final Map<String, ReviewedMapping> ticked) {
        this.ticked = new LinkedHashMap<>(ticked);
        mappings.redraw();
        showMarked();
    }

    /// @return The navigator that moves between the selected mapping's records.
    public ItemNavigator getNavigator() {
        return navigator;
    }

    /// @return How the mappings are sorted, for the request for them.
    public ColumnSortList getSortList() {
        return mappings.getColumnSortList();
    }

    /// @return The quick filter's text.
    public String getQuickFilter() {
        return quickFilter.getText();
    }

    /// Empties the quick filter, e.g. when another stream is chosen, without asking for the mappings again.
    public void clearQuickFilter() {
        quickFilter.setText("", false);
        quickFilter.setFilterError(null);
    }

    /// @param popupTextSupplier Gives the quick filter's help.
    public void registerPopupTextProvider(final Supplier<SafeHtml> popupTextSupplier) {
        quickFilter.registerPopupTextProvider(popupTextSupplier);
    }

    /// @return The task monitor that shows the pager's refresh button as busy.
    public TaskMonitorFactory getTaskMonitor() {
        return pager;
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

    /// @param onFilter Called with the quick filter's text when the user changes it.
    public void setOnFilter(final Consumer<String> onFilter) {
        this.onFilter = onFilter;
    }

    /// @param onSort Run when the user sorts by another column.
    public void setOnSort(final Runnable onSort) {
        this.onSort = onSort;
    }

    /// @param onMapping Called with the mapping selected, whether the user or the tab selected it.
    public void setOnMapping(final Consumer<ReviewedMapping> onMapping) {
        this.onMapping = onMapping;
    }

    /// @param onTick Called with a mapping and whether it is now marked, when the user ticks it.
    public void setOnTick(final BiConsumer<ReviewedMapping, Boolean> onTick) {
        this.onTick = onTick;
    }

    /// @param onSend Run when the user asks to send the note and the mappings marked.
    public void setOnSend(final Runnable onSend) {
        this.onSend = onSend;
    }

    @Override
    protected void onReadOnlyChange(final boolean readOnly) {
        // Nothing can be sent by someone who may not change the pipeline, so nothing can be marked either
        noteBox.setVisible(!readOnly);
        mappings.redraw();
    }

    // Says which mappings are marked, and enables sending them where there is something to send
    // Hides the row of choices where none is offered, so that it leaves no gap
    private void showChoosers() {
        choosers.setVisible(elementChooser.isVisible()
                            || translationChooser.isVisible()
                            || streamChooser.isVisible());
    }

    private void showMarked() {
        final Collection<ReviewedMapping> markedMappings = ticked.values();
        marked.setText(ReviewWords.marked(markedMappings));
        send.setText(ReviewWords.send(draft, markedMappings.size()));
        send.setEnabled(!isReadOnly()
                        && markedMappings.size() <= ReviewedMapping.MOST_MARKED
                        && (!markedMappings.isEmpty() || !NullSafe.isBlankString(note.getValue())));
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
        final Column<ReviewedMapping, TickBoxState> tick = DataGridUtil.updatableTickBoxColumnBuilder(
                        TickBoxState.createTickBoxFunc((ReviewedMapping row) -> ticked.containsKey(row.getKey())))
                .centerAligned()
                .enabledWhen(row -> !isReadOnly())
                .build();
        tick.setFieldUpdater((index, row, state) -> {
            if (!isReadOnly()) {
                onTick.accept(row, NullSafe.isTrue(state.toBoolean()));
            }
        });
        mappings.addColumn(tick,
                DataGridUtil.headingBuilder("Wrong")
                        .withToolTip("Tick each mapping it got wrong, to send examples of it back with your note.")
                        .build(),
                ColumnSizeConstants.ENABLED_COL);
        mappings.addResizableColumn(
                DataGridUtil.textColumnBuilder(ReviewWords::typeId)
                        .withSorting(ReviewedMapping.FIELD_TYPE_ID)
                        .build(),
                DataGridUtil.headingBuilder(ReviewedMapping.FIELD_TYPE_ID)
                        .withToolTip("The events' EventDetail/TypeId.")
                        .build(),
                ColumnSizeConstants.MEDIUM_COL);
        mappings.addResizableColumn(
                DataGridUtil.textColumnBuilder(ReviewedMapping::action)
                        .withSorting(ReviewedMapping.FIELD_ACTION)
                        .build(),
                DataGridUtil.headingBuilder(ReviewedMapping.FIELD_ACTION)
                        .withToolTip("What the events say happened: the EventDetail branch and its Action, e.g. "
                                     + "Authenticate / Logon. Or why the records became no event.")
                        .build(),
                240);
        mappings.addResizableColumn(
                DataGridUtil.textColumnBuilder(ReviewWords::outcome)
                        .withSorting(ReviewedMapping.FIELD_OUTCOME)
                        .build(),
                DataGridUtil.headingBuilder(ReviewedMapping.FIELD_OUTCOME)
                        .withToolTip("Whether the events say it succeeded or failed.")
                        .build(),
                ColumnSizeConstants.SMALL_COL);
        mappings.addResizableColumn(
                DataGridUtil.textColumnBuilder((ReviewedMapping row) -> String.valueOf(row.getRecords()))
                        .rightAligned()
                        .withSorting(ReviewedMapping.FIELD_RECORDS)
                        .build(),
                DataGridUtil.headingBuilder(ReviewedMapping.FIELD_RECORDS)
                        .withToolTip("How many of the stream's records it made this of.")
                        .rightAligned()
                        .build(),
                80);
        mappings.addResizableColumn(
                DataGridUtil.textColumnBuilder(ReviewWords::seen)
                        .withSorting(ReviewedMapping.FIELD_SEEN)
                        .build(),
                DataGridUtil.headingBuilder(ReviewedMapping.FIELD_SEEN)
                        .withToolTip("On the stream it learned from: how many of these records the AI was shown. "
                                     + "Where it saw none, it is guessing.")
                        .build(),
                120);
        mappings.addAutoResizableColumn(
                DataGridUtil.textColumnBuilder(ReviewWords::checks)
                        .withSorting(ReviewedMapping.FIELD_CHECKS)
                        .build(),
                DataGridUtil.headingBuilder(ReviewedMapping.FIELD_CHECKS)
                        .withToolTip("Whether what the records became meets the Learning Flow's checks for a "
                                     + "record.")
                        .build(),
                ColumnSizeConstants.MEDIUM_COL);
    }


    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, ReviewTab> {

    }
}
