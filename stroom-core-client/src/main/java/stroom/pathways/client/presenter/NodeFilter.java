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

package stroom.pathways.client.presenter;

import stroom.data.grid.client.PagerView;
import stroom.pathways.shared.pathway.PathNode;
import stroom.svg.shared.SvgImage;
import stroom.util.shared.NullSafe;
import stroom.widget.button.client.InlineSvgToggleButton;

import com.google.gwt.event.shared.HandlerRegistration;

import java.util.Objects;

/// Narrows a list to the node picked out on the drawing, and the button on the list's toolbar that
/// takes the narrowing off again.
///
/// Narrowing is asked for from the drawing, over the node it is about, so the button only undoes it
/// and is out of reach while there is nothing to undo.
public class NodeFilter {

    private static final String OFF_TITLE = "Right click a node on the drawing to filter";

    private final InlineSvgToggleButton button;
    private final String onTitle;
    private final Runnable changed;
    private Filter filter = Filter.OFF;
    private String selectedNode;

    /// @param view    the list's toolbar, which the button is added to.
    /// @param onTitle what the button says while there is a filter to take off.
    /// @param changed run whenever the node the list is narrowed to changes.
    NodeFilter(final PagerView view, final String onTitle, final Runnable changed) {
        this.onTitle = onTitle;
        this.changed = changed;
        button = new InlineSvgToggleButton();
        button.setSvg(SvgImage.FILTER);
        button.setTitle(OFF_TITLE);
        button.setEnabled(false);
        view.addButton(button);
    }

    /// Lets the button take the filter off.
    HandlerRegistration bind() {
        return button.addClickHandler(e -> set(Filter.OFF));
    }

    /// Moving to another node takes the filter off rather than quietly aiming it somewhere else. A
    /// filter that re-aimed itself would change what the list was showing while the reader was reading
    /// it, and leave them no way of telling which node it had settled on.
    void setSelectedNode(final PathNode node) {
        final String uuid = NullSafe.get(node, PathNode::getUuid);
        if (!Objects.equals(uuid, selectedNode)) {
            selectedNode = uuid;
            if (filter != Filter.OFF) {
                set(Filter.OFF);
            }
        }
    }

    /// Narrows the list, or stops narrowing it, and brings the button into line.
    void set(final Filter filter) {
        final String was = node();
        this.filter = filter;
        show();
        if (!Objects.equals(was, node())) {
            changed.run();
        }
    }

    /// Takes the filter off without telling the list, for a list that is about to be read afresh.
    void reset() {
        filter = Filter.OFF;
        show();
    }

    Filter get() {
        return filter;
    }

    /// The uuid of the node the list is narrowed to, or null where it is not. A filter with nothing
    /// picked out narrows nothing.
    String node() {
        return filter == Filter.SELECTED_NODE
                ? selectedNode
                : null;
    }

    private void show() {
        final boolean on = node() != null;
        button.setState(on);
        button.setEnabled(on);
        button.setTitle(on
                ? onTitle
                : OFF_TITLE);
    }

    /// Which rows a list is showing: all of them, or only those about the node picked out on the
    /// drawing.
    public enum Filter {
        OFF,
        SELECTED_NODE
    }
}
