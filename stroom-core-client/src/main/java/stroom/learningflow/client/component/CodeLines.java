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

import stroom.widget.component.client.AriaPanel;
import stroom.widget.text.client.InlineLabel;
import stroom.widget.text.client.Label;

import com.google.gwt.user.client.ui.FlowPanel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/// Text shown as code, a line at a time with each line numbered, in the code editor's colours but without
/// an editor: for a record and the event it became on the Mapping tab ([MappingTab]), where nothing is typed.
///
/// A line, or a span of a line, may be named by the key of a part of the mapping, so that it can be selected
/// and marked as linked to the selection ([TraceMarks]); its keyed lines are one tab stop, with the arrow keys
/// moving between them. It scrolls when long, so where no line can take the focus it takes the focus itself,
/// so that it can still be scrolled from the keyboard; its template names it (`role`, `ariaLabel`).
public class CodeLines extends AriaPanel {

    private final TraceMarks marks = new TraceMarks();
    /// Each keyed line and its key, to hide the lines not yet written while a record is stepped through.
    private final List<AriaPanel> keyedLines = new ArrayList<>();
    private final List<String> lineKeys = new ArrayList<>();

    /// Makes it, empty.
    public CodeLines() {
        setStyleName("code-lines");
        updateTabStop();
    }

    /// @param onSelect Called with the key of the line or span chosen.
    public void setOnSelect(final Consumer<String> onSelect) {
        marks.setOnSelect(onSelect);
    }

    /// @param onHover Called with the key of the line or span the pointer is over, and with null when it leaves.
    public void setOnHover(final Consumer<String> onHover) {
        marks.setOnHover(onHover);
    }

    /// Shows text, a line at a time.
    ///
    /// @param text The text; null or empty shows nothing.
    public void setText(final String text) {
        setText(text, List.of());
    }

    /// Shows text, a line at a time, with spans of it named by keys.
    ///
    /// @param text  The text; null or empty shows nothing.
    /// @param spans The spans, by offset into the text; a span across a line end is left out.
    public void setText(final String text, final List<Span> spans) {
        final List<String> lines = text == null || text.isEmpty()
                ? List.of()
                : List.of(text.split("\n", -1));
        clearLines();
        int offset = 0;
        for (int i = 0; i < lines.size(); i++) {
            final String line = lines.get(i);
            final List<Span> within = new ArrayList<>();
            for (final Span span : spans) {
                if (span.start() >= offset && span.end() <= offset + line.length() && span.start() < span.end()) {
                    within.add(new Span(span.start() - offset, span.end() - offset, span.key()));
                }
            }
            addLine(i, line, null, within);
            offset += line.length() + 1;
        }
        updateTabStop();
    }

    /// Shows lines, numbered from 1.
    ///
    /// @param lines The lines, without their line ends.
    public void setLines(final List<String> lines) {
        setLines(lines, Collections.nCopies(lines.size(), null));
    }

    /// Shows lines, numbered from 1, each named by a key.
    ///
    /// @param lines The lines, without their line ends.
    /// @param keys  Each line's key, in the same order; null for a line with none.
    public void setLines(final List<String> lines, final List<String> keys) {
        clearLines();
        for (int i = 0; i < lines.size(); i++) {
            addLine(i, lines.get(i), i < keys.size()
                    ? keys.get(i)
                    : null, List.of());
        }
        updateTabStop();
    }

    /// Marks the lines and spans of the part selected and those linked to it.
    ///
    /// @param selected The key selected, or null for none.
    /// @param linked   The keys linked to it, which include it.
    public void mark(final String selected, final Set<String> linked) {
        marks.mark(selected, linked);
    }

    /// Hides the keyed lines whose keys aren't among those given, so that the lines appear as they are written;
    /// lines with no key are always shown.
    ///
    /// @param written The keys of the lines to show; null shows every line.
    public void reveal(final Set<String> written) {
        for (int i = 0; i < keyedLines.size(); i++) {
            final boolean unwritten = written != null && !written.contains(lineKeys.get(i));
            keyedLines.get(i).setStyleName("code-lines__line--unwritten", unwritten);
            marks.setHidden(keyedLines.get(i), unwritten);
        }
        updateTabStop();
    }

    // One tab stop: a line if any can take the focus, or else the whole, to scroll it
    private void updateTabStop() {
        getElement().setTabIndex(marks.hasStop()
                ? -1
                : 0);
    }

    private void clearLines() {
        clear();
        marks.clear();
        keyedLines.clear();
        lineKeys.clear();
    }

    private void addLine(final int index, final String text, final String key, final List<Span> spans) {
        final AriaPanel row = new AriaPanel();
        row.setStyleName("code-lines__line");
        final Label number = new Label(String.valueOf(index + 1));
        number.setStyleName("code-lines__number");
        row.add(number);
        final FlowPanel content = new FlowPanel();
        content.setStyleName("code-lines__text");
        if (spans.isEmpty()) {
            content.add(span(text));
        } else {
            final List<Span> ordered = new ArrayList<>(spans);
            ordered.sort((a, b) -> Integer.compare(a.start(), b.start()));
            int at = 0;
            for (final Span span : ordered) {
                if (span.start() < at) {
                    continue;
                }
                if (span.start() > at) {
                    content.add(span(text.substring(at, span.start())));
                }
                final InlineLabel marked = span(text.substring(span.start(), span.end()));
                marks.add(marked, span.key(), "code-lines__span", false);
                content.add(marked);
                at = span.end();
            }
            if (at < text.length()) {
                content.add(span(text.substring(at)));
            }
        }
        row.add(content);
        if (key != null) {
            marks.add(row, key, "code-lines__line", true);
            keyedLines.add(row);
            lineKeys.add(key);
        }
        add(row);
    }


    private static InlineLabel span(final String text) {
        final InlineLabel span = new InlineLabel(text);
        span.setStyleName("code-lines__span");
        return span;
    }


    // --------------------------------------------------------------------------------


    /// A span of the text named by a key.
    ///
    /// @param start Where it starts, as an offset into the text.
    /// @param end   Where it ends, exclusive.
    /// @param key   The key of the part it shows.
    public record Span(int start, int end, String key) {

    }
}
