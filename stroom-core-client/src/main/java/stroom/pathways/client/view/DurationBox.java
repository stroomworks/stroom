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

package stroom.pathways.client.view;

import stroom.item.client.SelectionBox;

import com.google.gwt.user.client.ui.Composite;
import com.google.gwt.user.client.ui.FlowPanel;
import com.google.gwt.user.client.ui.TextBox;

/**
 * A duration typed as a number and a unit, down to nanoseconds.
 */
public class DurationBox extends Composite {

    private static final String DEFAULT_UNIT = "ms";

    private final TextBox number = new TextBox();
    private final SelectionBox<String> unit = new SelectionBox<>();

    public DurationBox() {
        number.addStyleName("constraint-duration-number");
        unit.addStyleName("constraint-duration-unit");
        for (final String name : DurationText.UNITS) {
            unit.addItem(name);
        }
        unit.setValue(DEFAULT_UNIT);
        final FlowPanel panel = new FlowPanel();
        panel.addStyleName("constraint-duration");
        panel.add(number);
        panel.add(unit);
        initWidget(panel);
    }

    /**
     * @return the duration in nanoseconds, or null where nothing, or no number of zero or more, has
     * been typed.
     */
    public Long getNanos() {
        return DurationText.parse(number.getText(), unit.getValue());
    }

    /**
     * Shows the duration in the largest unit it is at least one of, as an exact decimal so that
     * reading it back gives the same nanoseconds, or empty in milliseconds where it is null. Zero
     * keeps the unit already shown.
     */
    public void setNanos(final Long nanos) {
        if (nanos == null) {
            number.setText("");
            unit.setValue(DEFAULT_UNIT);
            return;
        }
        if (nanos == 0) {
            number.setText("0");
            return;
        }
        final String name = DurationText.unitOf(nanos);
        number.setText(DurationText.format(nanos, name));
        unit.setValue(name);
    }

    public void setEnabled(final boolean enabled) {
        number.setEnabled(enabled);
        unit.setEnabled(enabled);
    }
}
