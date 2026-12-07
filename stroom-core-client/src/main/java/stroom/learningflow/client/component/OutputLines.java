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

import stroom.learningflow.shared.MappingPreviewLeaf;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Works out which part of a mapping wrote each line of an event, as the Event pane ([EventPane]) shows it, so
/// that a line can be linked to its slot.
///
/// The stylesheet's output is indented XML, an element a line. Each line's path below the event is followed
/// from the tags (the first element is the event itself), and the line takes the slot of the value at that
/// path: the element's text where it holds text on the line, otherwise its first attribute that has a slot.
final class OutputLines {

    private OutputLines() {
    }

    /// @param lines  The output, a line at a time.
    /// @param leaves The values in the event, each with the slot that wrote it.
    /// @return The key of the slot each line shows, in line order; null for a line that shows none.
    static List<String> keys(final List<String> lines, final List<MappingPreviewLeaf> leaves) {
        final Map<String, String> slots = new HashMap<>();
        for (final MappingPreviewLeaf leaf : leaves) {
            if (leaf.getSlot() != null) {
                slots.putIfAbsent(leaf.getPath(), leaf.getSlot());
            }
        }
        final List<String> keys = new ArrayList<>();
        final List<String> path = new ArrayList<>();
        // The event's own element is the root of the paths, and not a step of them
        boolean inEvent = false;
        for (final String raw : lines) {
            final String line = raw.trim();
            String key = null;
            if (line.startsWith("</")) {
                if (!path.isEmpty()) {
                    path.remove(path.size() - 1);
                } else {
                    inEvent = false;
                }
            } else if (line.startsWith("<") && !line.startsWith("<?") && !line.startsWith("<!")) {
                final String name = name(line);
                final boolean closes = line.endsWith("/>") || line.contains("</" + name + ">");
                if (!inEvent) {
                    inEvent = !closes;
                } else {
                    final String at = join(path, name);
                    key = line.contains("</" + name + ">")
                            ? slots.get(at)
                            : null;
                    if (key == null) {
                        key = attributeSlot(line, at, slots);
                    }
                    if (!closes) {
                        path.add(name);
                    }
                }
            }
            keys.add(key);
        }
        return keys;
    }

    // The element's local name: what follows "<" up to a space, "/" or ">", without a prefix
    private static String name(final String line) {
        int end = 1;
        while (end < line.length() && " />\t".indexOf(line.charAt(end)) < 0) {
            end++;
        }
        final String name = line.substring(1, end);
        final int colon = name.indexOf(':');
        return colon < 0
                ? name
                : name.substring(colon + 1);
    }

    // The slot of the first attribute on the line that has one
    private static String attributeSlot(final String line, final String at, final Map<String, String> slots) {
        int equals = line.indexOf("=\"");
        while (equals > 0) {
            int start = equals - 1;
            while (start > 0 && line.charAt(start - 1) != ' ') {
                start--;
            }
            final String slot = slots.get(at + "/@" + line.substring(start, equals));
            if (slot != null) {
                return slot;
            }
            equals = line.indexOf("=\"", equals + 2);
        }
        return null;
    }

    private static String join(final List<String> path, final String name) {
        return path.isEmpty()
                ? name
                : String.join("/", path) + "/" + name;
    }
}
