/*
 * Copyright 2016-2026 Crown Copyright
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

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;

/// Describes what a schema says an element may contain, read from the XSD text and written for a model
/// to read when a candidate fails schema validation.
///
/// The children are listed in order, with optional ones marked `?`, repeating ones `*` or `+`, and a
/// choice shown as `(A | B)`. A required child that is itself complex is expanded one level, so that a
/// candidate can complete the element in one attempt rather than being told about one missing child per
/// turn. A required child whose type is an enumeration lists its values as `[A | B]`, so that the model
/// does not add the element with a value the schema does not allow. Named and inline complex types,
/// simple types, `ref`, `group` and `extension` are resolved; anything it cannot follow is left out
/// rather than guessed at.
public final class ContentModels {

    private static final String XS = XMLConstants.W3C_XML_SCHEMA_NS_URI;
    private static final int TEXT_LIMIT = 700;
    private static final int PARENTS_SHOWN = 3;
    private static final int VALUES_SHOWN = 8;
    /// How many named simple types are followed to reach a built-in one, against a cycle.
    private static final int MAX_DEPTH = 10;

    /// Every element declaration by local name; a name declared in several places has several.
    private final Map<String, List<Element>> elements = new HashMap<>();
    private final Map<String, Element> complexTypes = new HashMap<>();
    private final Map<String, Element> groups = new HashMap<>();
    /// Each attribute group, by name, so that a reference to one can be followed to its attributes.
    private final Map<String, Element> attributeGroups = new HashMap<>();
    /// Each global attribute, by name, so that a reference to one can be followed to its declaration.
    private final Map<String, Element> globalAttributes = new HashMap<>();
    /// Each named simple type, so that a type restricting a built-in one can be traced back to it.
    private final Map<String, Element> simpleTypes = new HashMap<>();
    /// The values of every named simple type that is an enumeration.
    private final Map<String, List<String>> enumerations = new HashMap<>();
    private final Set<String> targetNamespaces = new LinkedHashSet<>();

    /// Indexes the given schema texts. A schema text that does not parse is ignored, because the
    /// description is only a best-effort hint and the validator reports its own errors.
    ///
    /// @param schemaTexts The XSD texts of the schemas to describe.
    public ContentModels(final Collection<String> schemaTexts) {
        for (final String text : schemaTexts) {
            parse(text).ifPresent(document -> {
                final Element schema = document.getDocumentElement();
                if (schema.hasAttribute("targetNamespace")) {
                    targetNamespaces.add(schema.getAttribute("targetNamespace"));
                }
                index(schema);
            });
        }
    }

    /// The target namespace of the schemas' elements, where the schemas all agree on one.
    ///
    /// @return The namespace, or empty where there is none or more than one.
    public Optional<String> namespace() {
        return targetNamespaces.size() == 1
                ? Optional.of(targetNamespaces.iterator().next())
                : Optional.empty();
    }

    /// Describes the content model of every element declared with this name, each labelled with the
    /// element or type that contains the declaration, so that an element such as "Door" can be told apart
    /// where it is declared in two places with different meanings.
    ///
    /// @param elementName The element's local name.
    /// @return One description per distinct declaration.
    public List<String> describe(final String elementName) {
        final List<String> described = new ArrayList<>();
        for (final Element declaration : elements.getOrDefault(elementName, List.of())) {
            final List<Particle> particles = particles(declaration);
            if (particles.isEmpty()) {
                continue;
            }
            final String text = elementName + parentOf(declaration).map(parent -> " (in " + parent + ")").orElse("")
                                + " contains, in order: " + render(particles, true)
                                + alternativesTo(declaration).map(choice -> ". It is one alternative of " + choice
                                                                            + "; another may be simpler")
                                .orElse("");
            if (!described.contains(text)) {
                described.add(limit(text));
            }
        }
        return described;
    }

    /// Lists the elements a named element may contain, in the order the schema declares them, with the
    /// alternatives of a choice flattened into the list. This is enough to walk a schema from its root,
    /// which is what the generated summary of the target schema's structure does.
    ///
    /// Only the direct children are listed; what they contain is found by calling this for each child.
    ///
    /// @param elementName The element's local name.
    /// @return Its children's names, distinct, in order; empty where the schema declares no such element
    ///         or it holds no elements.
    public List<String> childrenOf(final String elementName) {
        final List<String> names = new ArrayList<>();
        for (final Element declaration : elements.getOrDefault(elementName, List.of())) {
            names(particles(declaration), names);
        }
        return names;
    }

    /// Lists the children of a named element that it may hold more than one of: those declared with a
    /// `maxOccurs` above one, and the alternatives of a choice that may repeat. In event-logging 4, `Events`
    /// holds an optional `SharingData` and then any number of `Event`, so only `Event` is listed.
    ///
    /// A sequence's own `maxOccurs` is not read, so a child that repeats only because the sequence around it
    /// does is not listed.
    ///
    /// @param elementName The element's local name.
    /// @return The names of its repeating children, distinct, in the order the schema declares them; empty
    ///         where the schema declares no such element or none of its children repeats.
    public List<String> repeatingChildrenOf(final String elementName) {
        final List<String> names = new ArrayList<>();
        for (final Element declaration : elements.getOrDefault(elementName, List.of())) {
            repeatingNames(particles(declaration), false, names);
        }
        return names;
    }

    /// Says whether an element holds a yes or no: every declaration of the name gives it the type
    /// `xs:boolean`. In event-logging, `Success` and `Permitted` are, and the schema says that leaving one
    /// out means true.
    ///
    /// @param elementName The element's local name.
    /// @return Whether it is declared, and declared only as a boolean.
    public boolean isBoolean(final String elementName) {
        final List<Element> declarations = elements.getOrDefault(elementName, List.of());
        return !declarations.isEmpty() && declarations.stream()
                .allMatch(declaration -> "boolean".equals(local(declaration.getAttribute("type"))));
    }

    /// Whether an element holds a date and time: every declaration of it has the type `xs:dateTime`, or a
    /// named simple type that restricts it, as event-logging's `TimeCreated` does.
    ///
    /// @param elementName The element's local name.
    /// @return Whether it is declared, and declared only as a date and time.
    public boolean isDateTime(final String elementName) {
        final List<Element> declarations = elements.getOrDefault(elementName, List.of());
        return !declarations.isEmpty() && declarations.stream()
                .allMatch(declaration -> "dateTime".equals(builtIn(local(declaration.getAttribute("type")))));
    }

    /// Says what the schema declares for the element at one path, following the declarations the path
    /// passes through rather than every element of the same name. Event-logging declares `Action` in each
    /// branch with its own values, so `EventDetail/Authenticate/Action` has `Logon` among them and
    /// `EventDetail/Process/Action` does not.
    ///
    /// Where a step matches several declarations (a name declared by two declarations of its parent, or a
    /// parent declared in several places), what they declare is put together: their values joined, and a
    /// type held only where every one of them has it.
    ///
    /// @param root  The local name of the element the path starts from, e.g. `Event`.
    /// @param steps The path's steps below it, e.g. `[EventDetail, Authenticate, Action]`. Empty for the
    ///              root itself.
    /// @return What is declared there, or empty where the schema declares no such path.
    public Optional<Declared> declaredAt(final String root, final List<String> steps) {
        final List<Element> current = declarationsAt(List.of(root), steps);
        if (current.isEmpty()) {
            return Optional.empty();
        }
        final List<String> values = new ArrayList<>();
        final List<String> types = new ArrayList<>();
        String documentation = null;
        for (final Element declaration : current) {
            for (final String value : allValuesOf(declaration)) {
                if (!values.contains(value)) {
                    values.add(value);
                }
            }
            types.add(builtIn(local(declaration.getAttribute("type"))));
            if (documentation == null) {
                documentation = documentationOf(declaration);
            }
        }
        return Optional.of(new Declared(
                List.copyOf(values),
                types.stream().allMatch("dateTime"::equals),
                types.stream().allMatch("boolean"::equals),
                documentation));
    }

    /// Lists what the element at one path may hold: its child elements, in the order the schema declares them,
    /// then its attributes. Each says whether it holds text, whether it holds elements or attributes of its
    /// own, and whether its text is a date and time, so that someone choosing a path can be offered only what
    /// the schema allows there, a level at a time. The path is followed as [#declaredAt] follows it; where a
    /// step matches several declarations, what they allow is put together.
    ///
    /// @param roots The local names of the elements a path may start from, e.g. `[Event]`. A path starts
    ///              from whichever of them the record is.
    /// @param steps The path's steps below the root, e.g. `[EventDetail, Authenticate]`. Empty for what a
    ///              root itself holds.
    /// @return What may be there, each name once; empty where the schema declares no such path, the path
    ///         ends at an attribute, or the element holds nothing.
    public List<Child> childrenAt(final Collection<String> roots, final List<String> steps) {
        if (steps.stream().anyMatch(step -> step.startsWith("@"))) {
            return List.of();
        }
        final Map<String, List<Element>> children = new LinkedHashMap<>();
        final Map<String, List<Element>> attributes = new LinkedHashMap<>();
        for (final String root : roots) {
            for (final Element declaration : declarationsAt(List.of(root), steps)) {
                final List<Particle> named = new ArrayList<>();
                namedParticles(particles(declaration), named);
                for (final Particle particle : named) {
                    final List<Element> declared = children.computeIfAbsent(particle.name(),
                            k -> new ArrayList<>());
                    resolve(particle.declaration()).stream()
                            .filter(resolved -> !declared.contains(resolved))
                            .forEach(declared::add);
                }
                for (final Element attribute : attributesOf(declaration)) {
                    attributes.computeIfAbsent(attribute.getAttribute("name"), k -> new ArrayList<>())
                            .add(attribute);
                }
            }
        }
        final List<Child> listed = new ArrayList<>();
        children.forEach((name, declarations) -> {
            if (!declarations.isEmpty()) {
                listed.add(new Child(name,
                        false,
                        declarations.stream().anyMatch(this::holdsText),
                        declarations.stream()
                                .anyMatch(declaration -> !particles(declaration).isEmpty()
                                                         || !attributesOf(declaration).isEmpty()),
                        declarations.stream().allMatch(this::isDateTime),
                        firstDocumentation(declarations)));
            }
        });
        attributes.forEach((name, declarations) -> listed.add(new Child(name,
                true,
                true,
                false,
                declarations.stream().allMatch(this::isDateTime),
                firstDocumentation(declarations))));
        return List.copyOf(listed);
    }

    // The declarations a path leads to from its roots, following each step through the declarations the
    // step before led to
    private List<Element> declarationsAt(final Collection<String> roots, final List<String> steps) {
        List<Element> current = new ArrayList<>();
        for (final String root : roots) {
            current.addAll(elements.getOrDefault(root, List.of()));
        }
        for (final String step : steps) {
            final List<Element> next = new ArrayList<>();
            for (final Element declaration : current) {
                final List<Particle> named = new ArrayList<>();
                namedParticles(particles(declaration), named);
                for (final Particle particle : named) {
                    if (step.equals(particle.name())) {
                        for (final Element resolved : resolve(particle.declaration())) {
                            if (!next.contains(resolved)) {
                                next.add(resolved);
                            }
                        }
                    }
                }
            }
            if (next.isEmpty()) {
                return List.of();
            }
            current = next;
        }
        return current;
    }

    // Whether an element or attribute declaration's text may be anything at all: a simple type, named or
    // inline, an element of no type (any type), or a complex type that is mixed or has simple content
    private boolean holdsText(final Element declaration) {
        if (declaration.hasAttribute("type")) {
            final Element complexType = complexTypes.get(local(declaration.getAttribute("type")));
            return complexType == null || complexHoldsText(complexType, 0);
        }
        final Element complexType = firstChild(declaration, "complexType");
        return complexType == null || complexHoldsText(complexType, 0);
    }

    private boolean complexHoldsText(final Element complexType, final int depth) {
        if ("true".equals(complexType.getAttribute("mixed")) || firstChild(complexType, "simpleContent") != null) {
            return true;
        }
        final Element complexContent = firstChild(complexType, "complexContent");
        if (complexContent == null) {
            return false;
        }
        if ("true".equals(complexContent.getAttribute("mixed"))) {
            return true;
        }
        final Element extension = firstChild(complexContent, "extension");
        final Element base = extension == null
                ? null
                : complexTypes.get(local(extension.getAttribute("base")));
        return base != null && depth < MAX_DEPTH && complexHoldsText(base, depth + 1);
    }

    // Whether a declaration's text is a date and time: its type, named or inline, comes down to xs:dateTime
    private boolean isDateTime(final Element declaration) {
        if (declaration.hasAttribute("type")) {
            return "dateTime".equals(builtIn(local(declaration.getAttribute("type"))));
        }
        final Element simpleType = firstChild(declaration, "simpleType");
        final Element restriction = simpleType == null
                ? null
                : firstChild(simpleType, "restriction");
        return restriction != null && "dateTime".equals(builtIn(local(restriction.getAttribute("base"))));
    }

    // The attributes an element declaration allows, through its complex type, the types that type extends,
    // and the attribute groups they refer to; a reference is followed to its global declaration, and an
    // attribute that is prohibited is left out
    private List<Element> attributesOf(final Element declaration) {
        final Element complexType = declaration.hasAttribute("type")
                ? complexTypes.get(local(declaration.getAttribute("type")))
                : firstChild(declaration, "complexType");
        final List<Element> attributes = new ArrayList<>();
        if (complexType != null) {
            collectAttributes(complexType, attributes, 0);
        }
        return attributes;
    }

    private void collectAttributes(final Element container, final List<Element> into, final int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        final NodeList children = container.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof final Element child) || !XS.equals(child.getNamespaceURI())) {
                continue;
            }
            switch (child.getLocalName()) {
                case "attribute" -> {
                    final Element attribute = child.hasAttribute("ref")
                            ? globalAttributes.get(local(child.getAttribute("ref")))
                            : child;
                    if (attribute != null && attribute.hasAttribute("name")
                        && !"prohibited".equals(child.getAttribute("use"))) {
                        into.add(attribute);
                    }
                }
                case "attributeGroup" -> {
                    final Element group = attributeGroups.get(local(child.getAttribute("ref")));
                    if (group != null) {
                        collectAttributes(group, into, depth + 1);
                    }
                }
                case "simpleContent", "complexContent" -> collectAttributes(child, into, depth);
                case "extension" -> {
                    final Element base = complexTypes.get(local(child.getAttribute("base")));
                    if (base != null) {
                        collectAttributes(base, into, depth + 1);
                    }
                    collectAttributes(child, into, depth);
                }
                case "restriction" -> collectAttributes(child, into, depth);
                default -> {
                }
            }
        }
    }

    private static String firstDocumentation(final List<Element> declarations) {
        return declarations.stream()
                .map(ContentModels::documentationOf)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    // Adds every named particle, including the options of a choice and the parts of a run, but not the
    // children a required child is expanded into for its description
    private static void namedParticles(final List<Particle> particles, final List<Particle> into) {
        for (final Particle particle : particles) {
            if (particle.name() != null) {
                into.add(particle);
            }
            if (particle.options() != null) {
                namedParticles(particle.options(), into);
            }
            if (particle.run() != null) {
                namedParticles(particle.run(), into);
            }
        }
    }

    // The declarations a particle's declaration stands for: itself, or where it is a `ref`, the global
    // declarations it refers to
    private List<Element> resolve(final Element declaration) {
        if (declaration == null) {
            return List.of();
        }
        if (!declaration.hasAttribute("ref")) {
            return List.of(declaration);
        }
        return elements.getOrDefault(local(declaration.getAttribute("ref")), List.of()).stream()
                .filter(global -> global.getParentNode() instanceof final Element parent
                                  && "schema".equals(parent.getLocalName()))
                .toList();
    }

    /// The values an element may hold where its type is an enumeration, named or inline, whether or not the
    /// element is required.
    private List<String> allValuesOf(final Element declaration) {
        if (declaration.hasAttribute("type")) {
            return enumerations.getOrDefault(local(declaration.getAttribute("type")), List.of());
        }
        final Element simpleType = firstChild(declaration, "simpleType");
        return simpleType == null
                ? List.of()
                : enumerationOf(simpleType);
    }

    /// The text of a declaration's first `xs:documentation`, with its white space collapsed; null where it
    /// has none.
    private static String documentationOf(final Element declaration) {
        final Element annotation = firstChild(declaration, "annotation");
        final Element documentation = annotation == null
                ? null
                : firstChild(annotation, "documentation");
        if (documentation == null) {
            return null;
        }
        final String text = documentation.getTextContent().replaceAll("\\s+", " ").strip();
        return text.isEmpty()
                ? null
                : text;
    }

    // The built-in type a named type comes down to, following restrictions of named simple types (event-
    // logging's DateTimeSimpleType restricts xs:dateTime); the name itself where it is not a named simple type
    private String builtIn(final String type) {
        String name = type;
        for (int depth = 0; depth < MAX_DEPTH && simpleTypes.containsKey(name); depth++) {
            final Element restriction = firstChild(simpleTypes.get(name), "restriction");
            if (restriction == null || !restriction.hasAttribute("base")) {
                break;
            }
            name = local(restriction.getAttribute("base"));
        }
        return name;
    }

    /// Lists the children a named element must contain: those its schema declares with a minimum of one,
    /// outside any choice. A child required by only some of an element's declarations is not listed, so
    /// that a name declared in several places is held only to what every declaration asks for.
    ///
    /// @param elementName The element's local name.
    /// @return The required children's names, in schema order; empty where there are none or no such
    ///         element is declared.
    public List<String> requiredChildrenOf(final String elementName) {
        List<String> required = null;
        for (final Element declaration : elements.getOrDefault(elementName, List.of())) {
            final List<String> names = new ArrayList<>();
            for (final Particle particle : particles(declaration)) {
                if (particle.name() != null && particle.minOccurs() > 0 && !names.contains(particle.name())) {
                    names.add(particle.name());
                }
            }
            if (required == null) {
                required = names;
            } else {
                required.retainAll(names);
            }
        }
        return required == null
                ? List.of()
                : List.copyOf(required);
    }

    /// Lists the choices a named element must make: each a choice it must hold one of, whose options are
    /// all plain elements that are themselves required, e.g. `Device | Door` in `EventSource`. A choice
    /// made by only some of an element's declarations is not listed, as with [#requiredChildrenOf].
    ///
    /// @param elementName The element's local name.
    /// @return The options of each required choice, in schema order; empty where there are none or no such
    ///         element is declared.
    public List<List<String>> requiredChoicesOf(final String elementName) {
        List<List<String>> required = null;
        for (final Element declaration : elements.getOrDefault(elementName, List.of())) {
            final List<List<String>> choices = new ArrayList<>();
            for (final Particle particle : particles(declaration)) {
                final List<String> options = requiredOptions(particle);
                if (!options.isEmpty() && !choices.contains(options)) {
                    choices.add(options);
                }
            }
            if (required == null) {
                required = choices;
            } else {
                required.retainAll(choices);
            }
        }
        return required == null
                ? List.of()
                : List.copyOf(required);
    }

    /// @return For a required choice, the element each option begins with, e.g. `Device` for an option
    ///         `(Device, Client?, Server?)`; empty where the particle is not a required choice, or one of its
    ///         options requires no element, so that the choice may be made by writing nothing.
    private static List<String> requiredOptions(final Particle particle) {
        if (particle.options() == null || particle.minOccurs() == 0) {
            return List.of();
        }
        final List<String> names = new ArrayList<>();
        for (final Particle option : particle.options()) {
            final String name = firstRequired(option);
            if (name == null) {
                return List.of();
            }
            names.add(name);
        }
        return List.copyOf(names);
    }

    /// @return The element a required option must hold first: the option itself where it is an element, or
    ///         the first required element of a sequence; null where it requires none.
    private static String firstRequired(final Particle option) {
        if (option.minOccurs() == 0) {
            return null;
        }
        if (option.name() != null) {
            return option.name();
        }
        if (option.run() != null) {
            for (final Particle part : option.run()) {
                if (part.name() != null && part.minOccurs() > 0) {
                    return part.name();
                }
            }
        }
        return null;
    }

    private static void names(final List<Particle> particles, final List<String> into) {
        for (final Particle particle : particles) {
            if (particle.name() != null && !into.contains(particle.name())) {
                into.add(particle.name());
            }
            if (particle.options() != null) {
                names(particle.options(), into);
            }
            if (particle.run() != null) {
                names(particle.run(), into);
            }
        }
    }

    // Adds the names of the particles that may occur more than once, either themselves or because the
    // choice or run they are part of may
    private static void repeatingNames(final List<Particle> particles,
                                       final boolean repeated,
                                       final List<String> into) {
        for (final Particle particle : particles) {
            final boolean repeats = repeated || particle.maxOccurs() > 1;
            if (particle.name() != null && repeats && !into.contains(particle.name())) {
                into.add(particle.name());
            }
            if (particle.options() != null) {
                repeatingNames(particle.options(), repeats, into);
            }
            if (particle.run() != null) {
                repeatingNames(particle.run(), repeats, into);
            }
        }
    }

    /// Explains the notation used in the descriptions, to be given once alongside the first hint.
    ///
    /// @return The legend.
    public static String legend() {
        return "? optional, * any number, + one or more, ( | ) one of, { } what a required child holds, "
               + "[ | ] the values allowed";
    }

    /// Where the element is one option of a choice in its parent, describes that choice, so that a model
    /// told what a complex element needs can also see what it could have used instead.
    private Optional<String> alternativesTo(final Element declaration) {
        for (Node node = declaration.getParentNode(); node != null; node = node.getParentNode()) {
            if (!(node instanceof final Element element) || !XS.equals(element.getNamespaceURI())) {
                return Optional.empty();
            }
            if ("choice".equals(element.getLocalName())) {
                final List<Particle> options = new ArrayList<>();
                collect(wrapChoice(element), options, 1);
                return options.isEmpty()
                        ? Optional.empty()
                        : Optional.of(options.get(0).render(false));
            }
            if ("element".equals(element.getLocalName()) || "complexType".equals(element.getLocalName())) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private static Element wrapChoice(final Element choice) {
        final Element holder = choice.getOwnerDocument().createElementNS(XS, "xs:sequence");
        holder.appendChild(choice.cloneNode(true));
        return holder;
    }

    /// Describes the elements that could contain both the child that appeared and the children the
    /// validator expected instead. These are the parents that a validation message such as *invalid
    /// content starting with 'Description'; one of {Type} expected* does not name.
    ///
    /// @param child    The child element that appeared.
    /// @param expected The children the validator expected instead.
    /// @return Up to three descriptions of likely parents.
    public List<String> describeParentsOf(final String child, final Collection<String> expected) {
        final Set<String> withChild = new LinkedHashSet<>(expected);
        withChild.add(child);
        final Candidates holdingChild = parentsHolding(withChild, expected);
        // A parent that requires what the validator expected is the most likely; one that can also hold
        // the child that appeared is more likely still. A child the model invented is in no parent, but
        // the expected names alone still identify where it was.
        final Candidates holdingExpected = parentsHolding(new LinkedHashSet<>(expected), expected);
        final List<String> described = !holdingChild.required().isEmpty()
                ? holdingChild.required()
                : !holdingExpected.required().isEmpty()
                        ? holdingExpected.required()
                        : !holdingChild.any().isEmpty()
                                ? holdingChild.any()
                                : holdingExpected.any();
        return described.size() > PARENTS_SHOWN
                ? described.subList(0, PARENTS_SHOWN)
                : described;
    }

    private Candidates parentsHolding(final Set<String> wanted, final Collection<String> expected) {
        final List<String> required = new ArrayList<>();
        final List<String> any = new ArrayList<>();
        for (final List<Element> declarations : elements.values()) {
            for (final Element declaration : declarations) {
                final List<Particle> particles = particles(declaration);
                if (!names(particles).containsAll(wanted)) {
                    continue;
                }
                final String text = limit(declaration.getAttribute("name") + " contains, in order: "
                                          + render(particles, true));
                final boolean requiresExpected = names(particles.stream()
                        .filter(particle -> particle.minOccurs() > 0)
                        .toList()).containsAll(expected);
                final List<String> into = requiresExpected
                        ? required
                        : any;
                if (!into.contains(text)) {
                    into.add(text);
                }
            }
        }
        return new Candidates(required, any);
    }

    private record Candidates(List<String> required, List<String> any) {

    }

    private void index(final Element node) {
        final NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof final Element child && XS.equals(child.getNamespaceURI())) {
                switch (child.getLocalName()) {
                    case "element" -> {
                        if (child.hasAttribute("name")) {
                            elements.computeIfAbsent(child.getAttribute("name"), k -> new ArrayList<>()).add(child);
                        }
                    }
                    case "complexType" -> {
                        if (child.hasAttribute("name") && child.getParentNode() == node
                            && "schema".equals(node.getLocalName())) {
                            complexTypes.put(child.getAttribute("name"), child);
                        }
                    }
                    case "group" -> {
                        if (child.hasAttribute("name")) {
                            groups.put(child.getAttribute("name"), child);
                        }
                    }
                    case "attributeGroup" -> {
                        if (child.hasAttribute("name")) {
                            attributeGroups.put(child.getAttribute("name"), child);
                        }
                    }
                    case "attribute" -> {
                        if (child.hasAttribute("name") && "schema".equals(node.getLocalName())) {
                            globalAttributes.put(child.getAttribute("name"), child);
                        }
                    }
                    case "simpleType" -> {
                        if (child.hasAttribute("name")) {
                            simpleTypes.put(child.getAttribute("name"), child);
                            final List<String> values = enumerationOf(child);
                            if (!values.isEmpty()) {
                                enumerations.put(child.getAttribute("name"), values);
                            }
                        }
                    }
                    default -> {
                    }
                }
                index(child);
            }
        }
    }

    /// The particles an element declaration holds, through its inline type or the named type it refers
    /// to.
    private List<Particle> particles(final Element declaration) {
        final Element type = declaration.hasAttribute("type")
                ? complexTypes.get(local(declaration.getAttribute("type")))
                : firstChild(declaration, "complexType");
        return type == null
                ? List.of()
                : particlesOfType(type, 0);
    }

    private List<Particle> particlesOfType(final Element complexType, final int depth) {
        final List<Particle> particles = new ArrayList<>();
        final Element complexContent = firstChild(complexType, "complexContent");
        final Element extension = complexContent == null
                ? null
                : firstChild(complexContent, "extension");
        if (extension != null) {
            final Element base = complexTypes.get(local(extension.getAttribute("base")));
            if (base != null && depth < 4) {
                particles.addAll(particlesOfType(base, depth + 1));
            }
            collect(extension, particles, depth);
        } else {
            collect(complexType, particles, depth);
        }
        return particles;
    }

    private void collect(final Element container, final List<Particle> into, final int depth) {
        final NodeList children = container.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof final Element child) || !XS.equals(child.getNamespaceURI())) {
                continue;
            }
            switch (child.getLocalName()) {
                case "sequence", "all" -> collect(child, into, depth);
                case "choice" -> {
                    final List<Particle> options = new ArrayList<>();
                    final NodeList alternatives = child.getChildNodes();
                    for (int j = 0; j < alternatives.getLength(); j++) {
                        if (!(alternatives.item(j) instanceof final Element alternative)
                            || !XS.equals(alternative.getNamespaceURI())) {
                            continue;
                        }
                        if ("sequence".equals(alternative.getLocalName()) || "all".equals(alternative.getLocalName())) {
                            // An alternative that is itself a sequence stays a sequence, not more alternatives.
                            final List<Particle> run = new ArrayList<>();
                            collect(alternative, run, depth);
                            if (run.size() == 1) {
                                options.add(run.get(0));
                            } else if (!run.isEmpty()) {
                                options.add(new Particle(null, null, minOccurs(alternative), maxOccurs(alternative),
                                        null, run, List.of(), null));
                            }
                        } else {
                            collect(wrap(alternative), options, depth);
                        }
                    }
                    if (!options.isEmpty()) {
                        into.add(new Particle(null, options, minOccurs(child), maxOccurs(child), null, null,
                                List.of(), null));
                    }
                }
                case "group" -> {
                    final Element group = groups.get(local(child.getAttribute("ref")));
                    if (group != null && depth < 4) {
                        collect(group, into, depth + 1);
                    }
                }
                case "element" -> into.add(element(child, depth));
                case "sequence-alternative" -> collect(child, into, depth);
                default -> {
                }
            }
        }
    }

    private Particle element(final Element declaration, final int depth) {
        final String name = declaration.hasAttribute("ref")
                ? local(declaration.getAttribute("ref"))
                : declaration.getAttribute("name");
        // A required complex child is expanded one level, so that completing the parent does not stop at it.
        List<Particle> within = null;
        if (depth == 0 && minOccurs(declaration) > 0) {
            final Element type = declaration.hasAttribute("type")
                    ? complexTypes.get(local(declaration.getAttribute("type")))
                    : firstChild(declaration, "complexType");
            if (type != null) {
                within = particlesOfType(type, depth + 1);
            }
        }
        return new Particle(name, null, minOccurs(declaration), maxOccurs(declaration), within, null,
                valuesOf(declaration), declaration);
    }

    /// The values a required element may hold where its type is an enumeration, named or inline.
    private List<String> valuesOf(final Element declaration) {
        if (minOccurs(declaration) == 0) {
            return List.of();
        }
        if (declaration.hasAttribute("type")) {
            return enumerations.getOrDefault(local(declaration.getAttribute("type")), List.of());
        }
        final Element simpleType = firstChild(declaration, "simpleType");
        return simpleType == null
                ? List.of()
                : enumerationOf(simpleType);
    }

    private static List<String> enumerationOf(final Element simpleType) {
        final Element restriction = firstChild(simpleType, "restriction");
        if (restriction == null) {
            return List.of();
        }
        final List<String> values = new ArrayList<>();
        final NodeList children = restriction.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof final Element child && XS.equals(child.getNamespaceURI())
                && "enumeration".equals(child.getLocalName()) && child.hasAttribute("value")) {
                values.add(child.getAttribute("value"));
            }
        }
        return values;
    }

    /// Wraps a single alternative of a choice in a container, so it can be collected by the same walk as
    /// any other container.
    private static Element wrap(final Element alternative) {
        final Element holder = alternative.getOwnerDocument().createElementNS(XS, "xs:sequence-alternative");
        holder.appendChild(alternative.cloneNode(true));
        return holder;
    }

    private static String render(final List<Particle> particles, final boolean open) {
        final StringBuilder text = new StringBuilder();
        for (final Particle particle : particles) {
            if (!text.isEmpty()) {
                text.append(", ");
            }
            text.append(particle.render(open));
        }
        return text.toString();
    }

    private static Set<String> names(final List<Particle> particles) {
        final Set<String> names = new LinkedHashSet<>();
        for (final Particle particle : particles) {
            if (particle.name() != null) {
                names.add(particle.name());
            }
            if (particle.options() != null) {
                names.addAll(names(particle.options()));
            }
        }
        return names;
    }

    private static Optional<String> parentOf(final Element declaration) {
        for (Node node = declaration.getParentNode(); node != null; node = node.getParentNode()) {
            if (node instanceof final Element element && XS.equals(element.getNamespaceURI())
                && "element".equals(element.getLocalName()) && element.hasAttribute("name")) {
                return Optional.of(element.getAttribute("name"));
            }
            if (node instanceof final Element element && "complexType".equals(element.getLocalName())
                && element.hasAttribute("name")) {
                return Optional.of(element.getAttribute("name"));
            }
        }
        return Optional.empty();
    }

    private static Element firstChild(final Element parent, final String localName) {
        final NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof final Element child && XS.equals(child.getNamespaceURI())
                && localName.equals(child.getLocalName())) {
                return child;
            }
        }
        return null;
    }

    private static int minOccurs(final Element particle) {
        return particle.hasAttribute("minOccurs")
                ? Integer.parseInt(particle.getAttribute("minOccurs"))
                : 1;
    }

    private static int maxOccurs(final Element particle) {
        if (!particle.hasAttribute("maxOccurs")) {
            return 1;
        }
        final String value = particle.getAttribute("maxOccurs");
        return "unbounded".equals(value)
                ? Integer.MAX_VALUE
                : Integer.parseInt(value);
    }

    private static String local(final String qualified) {
        final int colon = qualified.indexOf(':');
        return colon < 0
                ? qualified
                : qualified.substring(colon + 1);
    }

    private static String limit(final String text) {
        return text.length() <= TEXT_LIMIT
                ? text
                : text.substring(0, TEXT_LIMIT) + " …";
    }

    private static Optional<Document> parse(final String xsd) {
        if (xsd == null || xsd.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ConfinedXml.document(xsd));
        } catch (final ParserConfigurationException | SAXException | IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /// One thing an element may contain: a named child, a choice among `options`, or, as one option of a
    /// choice, a `run` of children in order. A named child keeps the `declaration` it was read from, which
    /// may be a `ref` to a global one; the others have none.
    private record Particle(String name,
                            List<Particle> options,
                            int minOccurs,
                            int maxOccurs,
                            List<Particle> within,
                            List<Particle> run,
                            List<String> values,
                            Element declaration) {

        String render(final boolean open) {
            final String body;
            if (options != null) {
                body = "(" + options.stream().map(option -> option.render(false)).collect(Collectors.joining(" | "))
                       + ")";
            } else if (run != null) {
                body = "(" + ContentModels.render(run, false) + ")";
            } else if (!values.isEmpty()) {
                body = name + " [" + String.join(" | ", values.size() > VALUES_SHOWN
                        ? values.subList(0, VALUES_SHOWN)
                        : values) + (values.size() > VALUES_SHOWN
                        ? " | …]"
                        : "]");
            } else {
                body = name + (open && within != null && !within.isEmpty()
                        ? " { " + ContentModels.render(within, false) + " }"
                        : "");
            }
            final String count = minOccurs == 0
                    ? (maxOccurs > 1
                            ? "*"
                            : "?")
                    : (maxOccurs > 1
                            ? "+"
                            : "");
            return body + count;
        }
    }

    /// One thing an element may hold, as [#childrenAt] lists it.
    ///
    /// @param name          Its local name, without the `@` an attribute's step in a path begins with.
    /// @param attribute     Whether it is an attribute rather than an element.
    /// @param text          Whether it may hold text, so that a path may end at it.
    /// @param holds         Whether it may hold elements or attributes of its own, so that a path may go on
    ///                      through it.
    /// @param dateTime      Whether its text is a date and time.
    /// @param documentation The text of its `xs:documentation`, or null where it has none.
    public record Child(String name,
                        boolean attribute,
                        boolean text,
                        boolean holds,
                        boolean dateTime,
                        String documentation) {

    }

    /// What a schema declares for the element at one path.
    ///
    /// @param values        The only values it may hold, where its type is an enumeration; else empty.
    /// @param dateTime      Whether it holds a date and time.
    /// @param bool          Whether it holds a yes or no.
    /// @param documentation The text of its `xs:documentation`, or null where it has none.
    public record Declared(List<String> values, boolean dateTime, boolean bool, String documentation) {

    }
}
