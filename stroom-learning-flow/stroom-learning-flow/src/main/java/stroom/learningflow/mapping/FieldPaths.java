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

import org.w3c.dom.Attr;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.xml.XMLConstants;

/// Names the fields of one record, the way a person reading the record would name them, so that the
/// review screen can say which field a value reads.
///
/// A field is a place in the record that holds a value: an attribute, or an element holding only text. Its
/// name is its path from the record down, and depends on what the records are:
///
/// - **Data Splitter output** (`records:2`): the `name` of each `data` element, e.g. `result`, or `outer/inner`
///   where `data` elements nest. The field's value is the `value` attribute, or the text where there is none.
/// - **JSON**: the `key` of each element, e.g. `client/ip`; an item of an array is numbered, e.g. `tags[2]`.
/// - **XML**: the element names, with `[@Name='…']` (or `name`, `key` or `id`) where siblings share a name
///   and that attribute tells them apart, as in `EventData/Data[@Name='TargetUserName']`, and numbered where
///   nothing does. An attribute is named with `@`, as in `System/TimeCreated/@SystemTime`.
///
/// The attribute that names a field (`name`, `key`, or the one in a predicate) is not a field itself: it
/// says where the field is, not what it holds.
public final class FieldPaths {

    private static final String DATA_NAME = "name";
    private static final String DATA_VALUE = "value";
    private static final String JSON_KEY = "key";
    /// The attributes that may tell same-named XML siblings apart, in the order they are tried.
    private static final List<String> QUALIFIERS = List.of("Name", "name", "key", "id");
    /// What a record that is only text is called.
    static final String TEXT = "text()";

    private FieldPaths() {
    }

    /// Names the fields of a record.
    ///
    /// @param record The record's element, in a namespace-aware DOM.
    /// @param kind   What the records are.
    /// @return Each field, in document order.
    public static List<Field> of(final Element record, final Mapping.InputKind kind) {
        Objects.requireNonNull(record);
        Objects.requireNonNull(kind);
        final List<Field> fields = new ArrayList<>();
        walk(record, "", null, kind, true, fields);
        return fields;
    }

    private static void walk(final Element element,
                             final String path,
                             final String qualifier,
                             final Mapping.InputKind kind,
                             final boolean isRecord,
                             final List<Field> fields) {
        final List<Element> children = children(element);
        attributes(element, path, qualifier, kind, isRecord, fields);
        if (children.isEmpty()) {
            text(element, path, kind, isRecord, fields);
            return;
        }
        final List<Step> steps = steps(children, kind);
        for (int i = 0; i < children.size(); i++) {
            final Step step = steps.get(i);
            walk(children.get(i), join(path, step.text()), step.qualifier(), kind, false, fields);
        }
    }

    private static void attributes(final Element element,
                                   final String path,
                                   final String qualifier,
                                   final Mapping.InputKind kind,
                                   final boolean isRecord,
                                   final List<Field> fields) {
        if (kind == Mapping.InputKind.JSON) {
            // JSON as XML holds its values in text; its attributes say how the JSON was written
            return;
        }
        final NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            final Attr attribute = (Attr) attributes.item(i);
            final String name = attribute.getLocalName() == null
                    ? attribute.getName()
                    : attribute.getLocalName();
            if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())
                || name.equals(qualifier)) {
                continue;
            }
            if (kind == Mapping.InputKind.RECORDS && !isRecord && name.equals(DATA_VALUE)) {
                fields.add(new Field(nameOf(path), element, name));
            } else {
                fields.add(new Field(join(path, "@" + name), element, name));
            }
        }
    }

    private static void text(final Element element,
                             final String path,
                             final Mapping.InputKind kind,
                             final boolean isRecord,
                             final List<Field> fields) {
        final boolean holdsText = !element.getTextContent().isBlank();
        final boolean field = switch (kind) {
            // A data element's value is its value attribute, where it has one
            case RECORDS -> !isRecord && !element.hasAttribute(DATA_VALUE);
            // An empty map or array, or a null, holds no value that could be changed
            case JSON -> holdsText || !(element.getLocalName().equals("map")
                                        || element.getLocalName().equals("array")
                                        || element.getLocalName().equals("null"));
            // An empty element with attributes is where its attributes are, not a field of its own
            case XML -> holdsText || !hasOwnAttributes(element);
        };
        if (field) {
            fields.add(new Field(nameOf(path), element, null));
        }
    }

    /// The step that names each child: its `name` or `key`, or its element name with whatever tells it apart
    /// from siblings of the same name.
    private static List<Step> steps(final List<Element> children, final Mapping.InputKind kind) {
        final List<Step> steps = new ArrayList<>();
        final Map<String, List<Element>> alike = new HashMap<>();
        int unkeyed = 0;
        for (final Element child : children) {
            final Step step = switch (kind) {
                case RECORDS -> child.hasAttribute(DATA_NAME)
                        ? new Step(child.getAttribute(DATA_NAME), DATA_NAME)
                        : new Step(child.getLocalName(), null);
                case JSON -> child.hasAttribute(JSON_KEY)
                        ? new Step(child.getAttribute(JSON_KEY), JSON_KEY)
                        // An item of an array is numbered, and joined to its array's path without a slash
                        : new Step("[" + ++unkeyed + "]", null);
                case XML -> new Step(child.getLocalName(), null);
            };
            steps.add(step);
            alike.computeIfAbsent(step.text(), ignored -> new ArrayList<>()).add(child);
        }
        final Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < steps.size(); i++) {
            final Step step = steps.get(i);
            final List<Element> same = alike.get(step.text());
            if (same.size() > 1) {
                final String qualifier = kind == Mapping.InputKind.XML
                        ? qualifier(same)
                        : null;
                final Element child = children.get(i);
                steps.set(i, qualifier == null
                        ? new Step(step.text() + "[" + seen.merge(step.text(), 1, Integer::sum) + "]",
                                step.qualifier())
                        : new Step(step.text() + "[@" + qualifier + "='" + child.getAttribute(qualifier) + "']",
                                qualifier));
            }
        }
        return steps;
    }

    /// The attribute every one of same-named siblings has, with a different value on each; null for none.
    private static String qualifier(final List<Element> same) {
        for (final String candidate : QUALIFIERS) {
            final Set<String> values = new HashSet<>();
            boolean tells = true;
            for (final Element element : same) {
                if (!element.hasAttribute(candidate) || !values.add(element.getAttribute(candidate))) {
                    tells = false;
                    break;
                }
            }
            if (tells) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean hasOwnAttributes(final Element element) {
        final NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attributes.item(i).getNamespaceURI())) {
                return true;
            }
        }
        return false;
    }

    private static List<Element> children(final Element element) {
        final List<Element> children = new ArrayList<>();
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof final Element inner) {
                children.add(inner);
            }
        }
        return children;
    }

    private static String join(final String path, final String step) {
        if (path.isEmpty()) {
            return step;
        }
        return step.startsWith("[")
                ? path + step
                : path + "/" + step;
    }

    private static String nameOf(final String path) {
        return path.isEmpty()
                ? TEXT
                : path;
    }


    // --------------------------------------------------------------------------------


    /// One field of a record.
    ///
    /// @param name      The field's name, e.g. `result` or `EventData/Data[@Name='TargetUserName']`.
    /// @param element   The element that holds the field.
    /// @param attribute The attribute that holds its value; null where the element's text does.
    public record Field(String name, Element element, String attribute) {

        public Field {
            Objects.requireNonNull(name);
            Objects.requireNonNull(element);
        }

        /// @return The field's value.
        public String value() {
            return attribute == null
                    ? element.getTextContent()
                    : element.getAttribute(attribute);
        }

        /// Changes the field's value in the DOM it belongs to.
        ///
        /// @param value The new value.
        public void set(final String value) {
            if (attribute == null) {
                element.setTextContent(value);
            } else {
                element.setAttribute(attribute, value);
            }
        }
    }


    // --------------------------------------------------------------------------------


    // How a child is named, and the attribute in that name, which is then not a field of the child's own
    private record Step(String text, String qualifier) {

    }
}
