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

import stroom.widget.button.client.LinkButton;
import stroom.widget.component.client.Component;
import stroom.widget.text.client.Label;
import stroom.widget.tickbox.client.TickBox;

import com.google.gwt.core.client.GWT;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.FlowPanel;
import com.google.gwt.user.client.ui.Widget;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/// The **review checklist** of the Mapping tab ([MappingTab]): the judgements to make before approving a
/// translation learned as a mapping ([ReviewChecklist]), by section, each with a tick box for a person to say
/// they agree and a button to show the part of the mapping it is about. Ticks aren't stored: they last while
/// the tab is open, and an item that comes back the same when the tab is read again keeps its tick.
public class ReviewChecklistPane extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);

    @UiField
    Label summary;
    @UiField
    FlowPanel items;

    private Consumer<String> onShow = key -> {
    };
    private List<ReviewChecklist.Item> shown = List.of();
    /// The items ticked, kept by what they say, so that an item that comes back the same keeps its tick.
    private final Set<ReviewChecklist.Item> ticked = new HashSet<>();

    /// Makes the pane, empty.
    public ReviewChecklistPane() {
        initWidget(BINDER.createAndBindUi(this));
    }

    /// @param onShow Called with the key of the part of the mapping an item is about, when a person asks to see
    ///               it.
    public void setOnShow(final Consumer<String> onShow) {
        this.onShow = onShow;
    }

    /// Shows the checklist. Items ticked before stay ticked where they come back the same.
    ///
    /// @param checklist The items.
    public void setItems(final List<ReviewChecklist.Item> checklist) {
        shown = new ArrayList<>(checklist);
        ticked.retainAll(new HashSet<>(shown));
        items.clear();
        String section = null;
        for (final ReviewChecklist.Item item : shown) {
            // A section of one item named as the section is headed by the item alone
            if (!Objects.equals(section, item.section()) && !item.section().equals(item.title())) {
                section = item.section();
                final Label heading = new Label(section);
                heading.setStyleName("review-checklist__section");
                items.add(heading);
            }
            items.add(item(item));
        }
        summarise();
    }

    /// @return The items not ticked, in order.
    public List<ReviewChecklist.Item> getUnticked() {
        final List<ReviewChecklist.Item> unticked = new ArrayList<>();
        for (final ReviewChecklist.Item item : shown) {
            if (!ticked.contains(item)) {
                unticked.add(item);
            }
        }
        return unticked;
    }

    /// @return How many items the checklist has.
    public int getSize() {
        return shown.size();
    }

    private FlowPanel item(final ReviewChecklist.Item item) {
        final FlowPanel row = new FlowPanel();
        row.setStyleName("review-checklist__item");
        final FlowPanel head = new FlowPanel();
        head.setStyleName("review-checklist__head");
        final TickBox tick = new TickBox();
        tick.addStyleName("allow-focus");
        tick.addStyleName("review-checklist__tick");
        tick.setLabel(item.title());
        tick.setValue(ticked.contains(item));
        tick.setOnChange(agreed -> {
            if (Boolean.TRUE.equals(agreed)) {
                ticked.add(item);
            } else {
                ticked.remove(item);
            }
            row.setStyleName("review-checklist__item--ticked", Boolean.TRUE.equals(agreed));
            summarise();
        });
        head.add(tick);
        if (item.key() != null) {
            final LinkButton show = new LinkButton("Show");
            show.addStyleName("review-checklist__show");
            show.setAriaLabel("Show " + item.title());
            show.setOnClick(() -> onShow.accept(item.key()));
            head.add(show);
        }
        row.add(head);
        final Label words = new Label(item.words());
        words.setStyleName("review-checklist__words");
        row.add(words);
        if (!item.parts().isEmpty()) {
            row.add(parts(item));
        }
        row.setStyleName("review-checklist__item--ticked", ticked.contains(item));
        return row;
    }

    // The parts an item is about, collapsed until asked for, each with a button to show it
    private Disclosure parts(final ReviewChecklist.Item item) {
        final Disclosure disclosure = new Disclosure();
        disclosure.addStyleName("review-checklist__parts");
        disclosure.setText(ReviewChecklist.partsText(item));
        for (final ReviewChecklist.Part part : item.parts()) {
            final FlowPanel line = new FlowPanel();
            line.setStyleName("review-checklist__part");
            final Label name = new Label(part.name());
            name.setStyleName("review-checklist__part-name");
            final LinkButton show = new LinkButton("Show");
            show.addStyleName("review-checklist__show");
            show.setAriaLabel("Show " + part.name());
            show.setOnClick(() -> onShow.accept(part.key()));
            line.add(name);
            line.add(show);
            disclosure.add(line);
        }
        return disclosure;
    }

    private void summarise() {
        summary.setText(ReviewChecklist.ticked(shown.size() - getUnticked().size(), shown.size()));
    }

    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, ReviewChecklistPane> {

    }
}
