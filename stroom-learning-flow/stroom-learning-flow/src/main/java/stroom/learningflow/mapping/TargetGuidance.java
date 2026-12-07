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

import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.scoring.ConfinedXml;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;

/// What a target schema tells a Learning Flow about writing it well, beyond its structure: a few sentences
/// on the schema as a whole, and the paths worth showing the model, each with what it is for.
///
/// A schema carries it in its own XSD, in `xs:schema/xs:annotation/xs:appinfo`, where validators ignore it:
///
/// ```xml
/// <lft:target xmlns:lft="urn:stroom:learning-flow:target:1">
///   <lft:guidance>Every Event has EventTime, EventSource and EventDetail.</lft:guidance>
///   <lft:path name="EventSource/Device">The host that wrote the record.</lft:path>
///   <lft:path name="EventSource/Device/HostName"/>
/// </lft:target>
/// ```
///
/// A path is written below the record element. One that ends where text is written is listed for the model
/// to write to; one that ends at an element holding others says what that element is for. Both are
/// optional, and so is the text of a path.
///
/// Event-logging's schemas carry none of this yet, so where the target is event-logging (or no target is
/// named) and its XSD has no annotation, a built-in copy in the same vocabulary is used instead. It is
/// written for every version of event-logging; a path a version does not have is left out when the list is
/// made ([TargetPaths]).
public final class TargetGuidance {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(TargetGuidance.class);

    /// The namespace of the annotation's elements.
    public static final String NAMESPACE = "urn:stroom:learning-flow:target:1";

    private static final String XS = XMLConstants.W3C_XML_SCHEMA_NS_URI;
    private static final String EVENT_LOGGING_RESOURCE = "event-logging-guidance.xml";
    private static final TargetGuidance NONE = new TargetGuidance(null, List.of());
    private static final TargetGuidance EVENT_LOGGING = readBuiltIn();

    private final String guidance;
    private final List<PathNote> paths;

    private TargetGuidance(final String guidance, final List<PathNote> paths) {
        this.guidance = guidance;
        this.paths = List.copyOf(paths);
    }

    /// Returns the guidance for a target schema: its XSD's own annotation where it has one; otherwise the
    /// built-in guidance for event-logging where the target is event-logging or none is named; otherwise
    /// none.
    ///
    /// @param target The target schema, or null where the document names none.
    /// @return The guidance, which may be empty.
    public static TargetGuidance of(final TargetSchema target) {
        if (target != null) {
            final Optional<TargetGuidance> own = fromSchema(target.text());
            if (own.isPresent()) {
                return own.get();
            }
        }
        return TargetSchema.isEventLoggingOrNone(target)
                ? EVENT_LOGGING
                : NONE;
    }

    /// Reads the annotation an XSD carries.
    ///
    /// @param xsd The XSD's text.
    /// @return The guidance, or empty where the XSD carries no annotation or does not parse.
    public static Optional<TargetGuidance> fromSchema(final String xsd) {
        final Optional<Document> document = parse(xsd);
        if (document.isEmpty()) {
            return Optional.empty();
        }
        final Element schema = document.get().getDocumentElement();
        for (final Element annotation : children(schema, XS, "annotation")) {
            for (final Element appinfo : children(annotation, XS, "appinfo")) {
                final List<Element> targets = children(appinfo, NAMESPACE, "target");
                if (!targets.isEmpty()) {
                    return Optional.of(read(targets.getFirst()));
                }
            }
        }
        return Optional.empty();
    }

    /// @return The built-in guidance for event-logging.
    public static TargetGuidance eventLogging() {
        return EVENT_LOGGING;
    }

    /// @return The sentences on the schema as a whole, or empty where there are none.
    public Optional<String> guidance() {
        return Optional.ofNullable(guidance);
    }

    /// @return The paths the guidance names, in the order it gives them.
    public List<PathNote> paths() {
        return paths;
    }

    /// @param path A path below the record element.
    /// @return What the guidance says of it, or empty where it says nothing.
    public Optional<String> noteOn(final String path) {
        return paths.stream()
                .filter(note -> note.path().equals(path))
                .map(PathNote::text)
                .filter(Objects::nonNull)
                .findFirst();
    }

    private static TargetGuidance read(final Element target) {
        final List<Element> guidance = children(target, NAMESPACE, "guidance");
        final List<PathNote> paths = new ArrayList<>();
        for (final Element path : children(target, NAMESPACE, "path")) {
            final String name = path.getAttribute("name").strip();
            if (!name.isEmpty()) {
                paths.add(new PathNote(name, text(path)));
            }
        }
        return new TargetGuidance(guidance.isEmpty()
                ? null
                : text(guidance.getFirst()), paths);
    }

    private static TargetGuidance readBuiltIn() {
        try (InputStream in = TargetGuidance.class.getResourceAsStream(EVENT_LOGGING_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("The built-in " + EVENT_LOGGING_RESOURCE + " is missing");
            }
            final Document document = ConfinedXml.document(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return read(document.getDocumentElement());
        } catch (final IOException | ParserConfigurationException | SAXException e) {
            throw new IllegalStateException("The built-in " + EVENT_LOGGING_RESOURCE + " cannot be read", e);
        }
    }

    // An element's text with its white space collapsed, as one paragraph; null where it holds none
    private static String text(final Element element) {
        final String text = element.getTextContent().replaceAll("\\s+", " ").strip();
        return text.isEmpty()
                ? null
                : text;
    }

    private static List<Element> children(final Element parent, final String namespace, final String localName) {
        final List<Element> found = new ArrayList<>();
        final NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            final Node node = nodes.item(i);
            if (node instanceof final Element child && namespace.equals(child.getNamespaceURI())
                && localName.equals(child.getLocalName())) {
                found.add(child);
            }
        }
        return found;
    }

    private static Optional<Document> parse(final String xsd) {
        if (xsd == null || xsd.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ConfinedXml.document(xsd));
        } catch (final ParserConfigurationException | SAXException | IOException | RuntimeException e) {
            LOGGER.debug(() -> LogUtil.message("The target schema does not parse, so it carries no guidance: {}",
                    e.getMessage()));
            return Optional.empty();
        }
    }


    // --------------------------------------------------------------------------------


    /// One path a target's guidance names.
    ///
    /// @param path The path below the record element, e.g. `EventSource/Device/HostName`.
    /// @param text What it is for, or null where the guidance only lists it.
    public record PathNote(String path, String text) {

    }
}
