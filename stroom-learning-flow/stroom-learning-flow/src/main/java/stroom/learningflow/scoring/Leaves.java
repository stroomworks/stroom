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

package stroom.learningflow.scoring;

import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

/// Reads XML as a flat set of *leaves*: each value it holds, keyed by a path that names where it sits.
/// [MarkerScorer] compares records and events through these.
///
/// - **An input record's fields** are its attribute values and text, keyed by a path such as
///   `records/record/data[@name='action']/@value` or `map/string[@key='kind']/text()`. An element that has a
///   `name` or `key` attribute is told apart by it, because that is how `records:2` and JSON-as-XML name
///   their fields; same-named siblings that are still alike are numbered.
/// - **An output's events** are read the same way but keyed by element names only, from the event down,
///   such as `EventDetail/Authenticate/Action`. Every element is a leaf, holding its own text or nothing,
///   so that which element was written (`Network/Deny` or `Network/Permit`) is a difference too. Where a
///   record became several events, each path holds all its values.
public final class Leaves {

    /// The value a path has in an event that does not write it.
    static final String ABSENT = "∅";

    private static final String SKIPS = DeclaredSkips.NAMESPACE;
    private static final String NAME = "name";
    private static final String KEY = "key";
    /// The attributes that name an element as a field, in the order they are tried.
    private static final List<String> QUALIFIERS = List.of(NAME, "Name", KEY, "Key");

    private Leaves() {
    }

    /// Reads an input record's fields.
    ///
    /// @param record One record, as an XML document.
    /// @return Each field's path and value, in document order; empty where the record does not parse.
    public static Map<String, String> fields(final String record) {
        final Map<String, String> fields = new LinkedHashMap<>();
        final Optional<Document> document = parse(record);
        if (document.isPresent()) {
            final Map<String, Node> nodes = new LinkedHashMap<>();
            final Element root = document.get().getDocumentElement();
            index(root, step(root), nodes);
            nodes.forEach((path, node) -> fields.put(path, node.getNodeValue()));
        }
        return fields;
    }

    /// Changes one field of an input record.
    ///
    /// @param record One record, as an XML document.
    /// @param path   The field's path, as [#fields] gives it.
    /// @param value  Its new value.
    /// @return The changed record, or empty where it does not parse or has no such field.
    public static Optional<String> withField(final String record, final String path, final String value) {
        final Optional<Document> document = parse(record);
        if (document.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, Node> nodes = new LinkedHashMap<>();
        final Element root = document.get().getDocumentElement();
        index(root, step(root), nodes);
        final Node node = nodes.get(path);
        if (node == null) {
            return Optional.empty();
        }
        node.setNodeValue(value);
        return serialise(document.get());
    }

    /// Reads the events in a step's output for one record.
    ///
    /// @param output The step's output.
    /// @return Each path in the events, with its value; empty where the output holds no event (it is empty,
    ///         does not parse, or declares the record skipped).
    static Optional<Map<String, String>> events(final String output) {
        if (output == null || output.isBlank()) {
            return Optional.empty();
        }
        final Optional<Document> document = parse(output);
        if (document.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, Set<String>> values = new TreeMap<>();
        int events = 0;
        for (Node child = document.get().getDocumentElement().getFirstChild();
                child != null;
                child = child.getNextSibling()) {
            // An event holding an unexpected marker inside it is not an event either: the record is unexpected
            if (child instanceof final Element event && !SKIPS.equals(event.getNamespaceURI())
                && event.getElementsByTagNameNS(SKIPS, DeclaredSkips.UNEXPECTED).getLength() == 0) {
                events++;
                collect(event, "", values);
            }
        }
        if (events == 0) {
            return Optional.empty();
        }
        final Map<String, String> leaves = new TreeMap<>();
        values.forEach((path, held) -> leaves.put(path, String.join(" | ", held)));
        return Optional.of(leaves);
    }

    /// Collects the leaves of an event, below the event element itself.
    private static void collect(final Element element,
                                final String path,
                                final Map<String, Set<String>> values) {
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof final Element inner) {
                final String innerPath = path.isEmpty()
                        ? inner.getLocalName()
                        : path + "/" + inner.getLocalName();
                values.computeIfAbsent(innerPath, ignored -> new TreeSet<>()).add(ownText(inner));
                collect(inner, innerPath, values);
            }
        }
        final NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            final Attr attribute = (Attr) attributes.item(i);
            if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())) {
                values.computeIfAbsent(path + "/@" + attribute.getLocalName(), ignored -> new TreeSet<>())
                        .add(attribute.getValue());
            }
        }
    }

    /// @return The element's own text, not its descendants', with white space normalised.
    private static String ownText(final Element element) {
        final StringBuilder text = new StringBuilder();
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (isText(child)) {
                text.append(child.getNodeValue());
            }
        }
        return text.toString().strip().replaceAll("\\s+", " ");
    }

    /// Indexes the attribute and text nodes of an input record by their paths.
    ///
    /// @param element The element.
    /// @param path    The element's own path.
    /// @param nodes   Where the nodes are put, by path.
    private static void index(final Element element, final String path, final Map<String, Node> nodes) {
        final NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            final Attr attribute = (Attr) attributes.item(i);
            final String name = attribute.getLocalName();
            if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())
                && !name.equals(qualifier(element))) {
                nodes.put(path + "/@" + name, attribute);
            }
        }
        final Map<String, Integer> counts = new HashMap<>();
        final List<Element> children = new ArrayList<>();
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof final Element inner) {
                children.add(inner);
                counts.merge(step(inner), 1, Integer::sum);
            } else if (isText(child) && !child.getNodeValue().isBlank()) {
                nodes.putIfAbsent(path + "/text()", child);
            }
        }
        // A child is numbered only where it has a sibling with the same step, so that a record whose
        // repeated element happens to appear once is keyed the same way as most records are
        final Map<String, Integer> seen = new HashMap<>();
        for (final Element child : children) {
            final String step = step(child);
            final int at = seen.merge(step, 1, Integer::sum);
            final String childPath = counts.get(step) > 1
                    ? path + "/" + step + "[" + at + "]"
                    : path + "/" + step;
            index(child, childPath, nodes);
        }
    }

    private static boolean isText(final Node node) {
        return node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE;
    }

    /// @return The element's path step: its local name, and its `name` or `key` where it has one.
    private static String step(final Element element) {
        final String qualifier = qualifier(element);
        return qualifier == null
                ? element.getLocalName()
                : element.getLocalName() + "[@" + qualifier + "='" + element.getAttribute(qualifier) + "']";
    }

    /// @return The attribute that names this element as a field (`name`, then `key`, in either case, as
    ///         Windows writes `<Data Name="TargetUserName">`), or null.
    private static String qualifier(final Element element) {
        for (final String attribute : QUALIFIERS) {
            if (element.hasAttribute(attribute)) {
                return attribute;
            }
        }
        return null;
    }

    private static Optional<Document> parse(final String xml) {
        try {
            return Optional.of(ConfinedXml.document(xml));
        } catch (final Exception e) {
            return Optional.empty();
        }
    }

    private static Optional<String> serialise(final Document document) {
        try {
            final TransformerFactory factory = TransformerFactory.newDefaultInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            final Transformer transformer = factory.newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            final StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(document), new StreamResult(writer));
            return Optional.of(writer.toString());
        } catch (final TransformerException e) {
            return Optional.empty();
        }
    }
}
