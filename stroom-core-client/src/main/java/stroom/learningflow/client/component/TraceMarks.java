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

import com.google.gwt.dom.client.Element;
import com.google.gwt.dom.client.EventTarget;
import com.google.gwt.event.dom.client.ClickEvent;
import com.google.gwt.event.dom.client.KeyCodes;
import com.google.gwt.event.dom.client.KeyDownEvent;
import com.google.gwt.event.dom.client.MouseOutEvent;
import com.google.gwt.event.dom.client.MouseOverEvent;
import com.google.gwt.user.client.ui.Widget;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/// The parts of a pane of the Mapping tab ([MappingTab]) that a person can select, each named by its key
/// ([stroom.learningflow.shared.MappingKeys]): it wires each one to be clicked, chosen from the keyboard with
/// Enter or Space, and hovered, and marks each as selected or linked to the selection.
///
/// The parts reached from the keyboard are one tab stop, a roving tabindex as on the route map ([RouteMap]):
/// only one of them is in the tab order at a time, and the arrow keys, Home and End move the focus between
/// them. The one in the tab order is the last one moved to or chosen, or else the first that shows the part
/// selected, so that Tab comes back to where the person was, or to what the other panes selected. It is
/// remembered by key when the parts are made again, as when another record is shown.
///
/// Each part is marked with its own block's modifiers, `<element>--selected` and `<element>--linked`, so that
/// each block styles its own marks.
final class TraceMarks {

    private final List<Entry> entries = new ArrayList<>();
    private final Set<Widget> hidden = new HashSet<>();
    private Consumer<String> onSelect = key -> {
    };
    private Consumer<String> onHover = key -> {
    };
    /// The part in the tab order, or null if no part is reached from the keyboard.
    private Entry stop;
    /// The key of the part last moved to or chosen, to put the same part in the tab order when they are made
    /// again.
    private String stopKey;

    /// @param onSelect Called with the key of the part chosen.
    void setOnSelect(final Consumer<String> onSelect) {
        this.onSelect = onSelect;
    }

    /// @param onHover Called with the key of the part the pointer is over, and with null when it leaves.
    void setOnHover(final Consumer<String> onHover) {
        this.onHover = onHover;
    }

    /// Forgets every part, when what shows them is filled again.
    void clear() {
        entries.clear();
        hidden.clear();
        stop = null;
    }

    /// @return Whether a part is in the tab order and shown, so that what holds the parts needn't be in it too.
    boolean hasStop() {
        return stop != null && !hidden.contains(stop.widget);
    }

    /// Makes a part selectable.
    ///
    /// @param widget    The part.
    /// @param key       Its key.
    /// @param element   Its BEM element class, e.g. `code-lines__line`, whose modifiers mark it.
    /// @param focusable Whether it is reached from the keyboard and chosen with Enter or Space; one that isn't
    ///                  is only clicked, as where another part says the same.
    void add(final Widget widget, final String key, final String element, final boolean focusable) {
        final Entry entry = new Entry(widget, key, element, focusable);
        entries.add(entry);
        widget.addStyleName(element + "--keyed");
        widget.addDomHandler(event -> {
            event.stopPropagation();
            // Focused, so that the keys that act on the selection (Esc) reach the tab from here
            if (focusable) {
                moveTo(entry);
            }
            onSelect.accept(key);
        }, ClickEvent.getType());
        widget.addDomHandler(event -> onHover.accept(key), MouseOverEvent.getType());
        widget.addDomHandler(event -> {
            final EventTarget to = event.getNativeEvent().getRelatedEventTarget();
            if (to == null || !Element.is(to) || !widget.getElement().isOrHasChild(Element.as(to))) {
                onHover.accept(null);
            }
        }, MouseOutEvent.getType());
        if (focusable) {
            widget.getElement().setTabIndex(-1);
            widget.getElement().setAttribute("role", "button");
            widget.addDomHandler(event -> onKeyDown(entry, event), KeyDownEvent.getType());
            if (stop == null || (key.equals(stopKey) && !stop.key.equals(stopKey))) {
                makeStop(entry);
            }
        }
    }

    /// Hides or shows a part, as a line of an event not yet written; a hidden part is passed over by the arrow
    /// keys, and isn't left in the tab order.
    ///
    /// @param widget   The part.
    /// @param isHidden Whether it is hidden.
    void setHidden(final Widget widget, final boolean isHidden) {
        if (isHidden) {
            hidden.add(widget);
        } else {
            hidden.remove(widget);
        }
        if (stop == null || hidden.contains(stop.widget)) {
            final List<Entry> reachable = reachable();
            if (!reachable.isEmpty()) {
                makeStop(reachable.get(0));
            }
        }
    }

    /// Marks the selected part and those linked to it, and unmarks the rest. The selected part is put in the tab
    /// order, unless the part with the focus already shows it.
    ///
    /// @param selected The key selected, or null for none.
    /// @param linked   The keys linked to it, which include it.
    void mark(final String selected, final Set<String> linked) {
        for (final Entry entry : entries) {
            final boolean isSelected = entry.key.equals(selected);
            entry.widget.setStyleName(entry.element + "--selected", isSelected);
            entry.widget.setStyleName(entry.element + "--linked", !isSelected && linked.contains(entry.key));
            if (entry.focusable) {
                entry.widget.getElement().setAttribute("aria-pressed", String.valueOf(isSelected));
            }
        }
        if (selected != null && (stop == null || !stop.key.equals(selected) || !hasFocus(stop))) {
            reachable().stream()
                    .filter(entry -> entry.key.equals(selected))
                    .findFirst()
                    .ifPresent(this::makeStop);
        }
    }

    private void onKeyDown(final Entry entry, final KeyDownEvent event) {
        final int code = event.getNativeKeyCode();
        if (code == KeyCodes.KEY_ENTER || code == KeyCodes.KEY_SPACE) {
            event.preventDefault();
            event.stopPropagation();
            stopKey = entry.key;
            onSelect.accept(entry.key);
            return;
        }
        final List<Entry> reachable = reachable();
        final int at = reachable.indexOf(entry);
        if (at < 0) {
            return;
        }
        final Entry to;
        switch (code) {
            case KeyCodes.KEY_DOWN -> to = reachable.get(Math.min(reachable.size() - 1, at + 1));
            case KeyCodes.KEY_UP -> to = reachable.get(Math.max(0, at - 1));
            case KeyCodes.KEY_HOME -> to = reachable.get(0);
            case KeyCodes.KEY_END -> to = reachable.get(reachable.size() - 1);
            default -> {
                return;
            }
        }
        event.preventDefault();
        event.stopPropagation();
        moveTo(to);
    }

    private void moveTo(final Entry entry) {
        makeStop(entry);
        stopKey = entry.key;
        entry.widget.getElement().focus();
    }

    private void makeStop(final Entry entry) {
        if (stop != null && stop != entry) {
            stop.widget.getElement().setTabIndex(-1);
        }
        stop = entry;
        entry.widget.getElement().setTabIndex(0);
    }

    // The parts reached from the keyboard, in order, leaving out those hidden
    private List<Entry> reachable() {
        final List<Entry> reachable = new ArrayList<>();
        for (final Entry entry : entries) {
            if (entry.focusable && !hidden.contains(entry.widget)) {
                reachable.add(entry);
            }
        }
        return reachable;
    }

    private static boolean hasFocus(final Entry entry) {
        return entry.widget.getElement() == activeElement();
    }

    private static native Element activeElement() /*-{
        return $doc.activeElement;
    }-*/;


    // --------------------------------------------------------------------------------


    private record Entry(Widget widget, String key, String element, boolean focusable) {

    }
}
