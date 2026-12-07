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

package stroom.learningflow.mapping;

import stroom.learningflow.shared.MappingKeys;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonStreamContext;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/// The mapping as the model wrote it, a line at a time, each line with the key ([MappingKeys]) of the part of the
/// mapping it belongs to, so that the review screen's JSON view links to the record and the event as its readable
/// view does. A line belongs to the part of the first value on it that belongs to one: a value, a table (its
/// `from` and `match`, and a line of several rows), a row, the time, a slot, or a kind (its `name`, `when` and
/// `skip`). A closing bracket belongs to what it closes.
///
/// JSON written on one line is laid out a part a line first, since one line can't be read or linked.
///
/// @param text The JSON, laid out.
/// @param keys The key of each line, in order; empty for a line that belongs to no part, such as the input's.
public record MappingJsonLines(String text, List<String> keys) {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public MappingJsonLines {
        Objects.requireNonNull(text);
        keys = List.copyOf(keys);
    }

    /// Reads the JSON's lines.
    ///
    /// @param json    The mapping as the model wrote it.
    /// @param mapping The mapping it was read as, which names its kinds in order.
    /// @return The lines and their keys; every key empty where the JSON can't be read.
    public static MappingJsonLines of(final String json, final Mapping mapping) {
        final String text = laidOut(Objects.requireNonNullElse(json, ""));
        final int lines = text.split("\n", -1).length;
        final List<String> keys = new ArrayList<>(Collections.nCopies(lines, ""));
        try (JsonParser parser = MAPPER.createParser(text)) {
            for (JsonToken token = parser.nextToken(); token != null; token = parser.nextToken()) {
                final int line = (int) parser.currentTokenLocation().getLineNr() - 1;
                final String key = key(path(parser.getParsingContext()), mapping);
                if (line >= 0 && line < lines && keys.get(line).isEmpty() && key != null) {
                    keys.set(line, key);
                }
            }
        } catch (final IOException | RuntimeException e) {
            return new MappingJsonLines(text, Collections.nCopies(lines, ""));
        }
        return new MappingJsonLines(text, keys);
    }

    // JSON on one line, laid out a part a line in the order written; any other JSON as it is
    private static String laidOut(final String json) {
        if (json.strip().indexOf('\n') >= 0) {
            return json;
        }
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(MAPPER.readTree(json));
        } catch (final IOException | RuntimeException e) {
            return json;
        }
    }

    // The names and array places from the root down to where the parser is: for a value or a field's name, the
    // field's; for the start of an object or array, the field holding it; for its end, the same
    private static List<String> path(final JsonStreamContext context) {
        final List<String> path = new ArrayList<>();
        for (JsonStreamContext at = context; at != null && !at.inRoot(); at = at.getParent()) {
            if (at.inObject() && at.getCurrentName() != null) {
                path.addFirst(at.getCurrentName());
            } else if (at.inArray() && at.hasCurrentIndex()) {
                path.addFirst(String.valueOf(at.getCurrentIndex()));
            }
        }
        return path;
    }

    private static String key(final List<String> path, final Mapping mapping) {
        if (path.size() < 2 && !(path.size() == 1 && "time".equals(path.getFirst()))) {
            return null;
        }
        return switch (path.getFirst()) {
            case "values" -> MappingKeys.value(path.get(1));
            case "tables" -> path.size() >= 4 && "rows".equals(path.get(2))
                    ? MappingKeys.row(path.get(1), path.get(3))
                    : MappingKeys.table(path.get(1));
            case "time" -> MappingKeys.TIME;
            case "event" -> MappingKeys.slot(null, path.get(1));
            case "kinds" -> kind(path, mapping);
            default -> null;
        };
    }

    private static String kind(final List<String> path, final Mapping mapping) {
        final int index;
        try {
            index = Integer.parseInt(path.get(1));
        } catch (final NumberFormatException e) {
            return null;
        }
        if (index < 0 || index >= mapping.kinds().size()) {
            return null;
        }
        final String name = mapping.kinds().get(index).name();
        return path.size() >= 4 && "event".equals(path.get(2))
                ? MappingKeys.slot(name, path.get(3))
                : MappingKeys.kind(name);
    }
}
