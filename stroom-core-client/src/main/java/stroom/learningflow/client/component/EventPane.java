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

import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.widget.component.client.Component;
import stroom.widget.text.client.Label;

import com.google.gwt.core.client.GWT;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.Widget;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/// The **Event** pane of the Mapping tab ([MappingTab]): what the translation's stylesheet made of one record,
/// in words (an event, or why it was skipped or held for relearning, and for a record held, that serving would
/// hold the stream and learn again), then as the stylesheet wrote it, each line of an event selectable as the
/// slot that wrote it.
public class EventPane extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);

    @UiField
    Label outcome;
    @UiField
    Label held;
    @UiField
    Label unexplained;
    @UiField
    CodeLines output;

    /// Makes the pane, empty.
    public EventPane() {
        initWidget(BINDER.createAndBindUi(this));
    }

    /// @param onSelect Called with the key of the slot whose line was chosen.
    public void setOnSelect(final Consumer<String> onSelect) {
        output.setOnSelect(onSelect);
    }

    /// @param onHover Called with the key of the slot whose line the pointer is over, and with null when it leaves.
    public void setOnHover(final Consumer<String> onHover) {
        output.setOnHover(onHover);
    }

    /// Shows only the lines of the event written so far, while a record is stepped through.
    ///
    /// @param written The keys of the slots written so far; null shows the whole output.
    public void reveal(final Set<String> written) {
        output.reveal(written);
    }

    /// Marks the lines written by the parts linked to the part selected.
    ///
    /// @param selected The key selected, or null for none.
    /// @param linked   The keys linked to it, which include it.
    public void mark(final String selected, final Set<String> linked) {
        output.mark(selected, linked);
    }

    /// Shows what a record became.
    ///
    /// @param record The record; null shows nothing.
    public void setRecord(final MappingPreviewRecord record) {
        outcome.setText(MappingWords.outcome(record));
        outcome.setStyleName("event-pane__outcome");
        if (record != null && record.getOutcome() != MappingPreviewRecord.Outcome.EVENT) {
            outcome.addStyleName(record.getOutcome() == MappingPreviewRecord.Outcome.HELD
                    ? "event-pane__outcome--held"
                    : "event-pane__outcome--skipped");
        }
        held.setVisible(record != null && record.getOutcome() == MappingPreviewRecord.Outcome.HELD);
        unexplained.setVisible(record != null && !record.isExplained());
        final List<String> lines = record == null || record.getOutput() == null
                ? List.of()
                : List.of(record.getOutput().split("\n", -1));
        // Linked to the mapping only where the mapping accounts for what was written
        output.setLines(lines, record != null && record.isExplained()
                ? OutputLines.keys(lines, record.getLeaves())
                : List.of());
    }

    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, EventPane> {

    }
}
