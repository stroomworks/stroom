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

import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/// Defines how a translation declares that a record is deliberately not an event, and provides helpers to
/// recognise and remove those declarations.
///
/// Plenty of feeds legitimately produce fewer events than records (e.g. a header line, a column banner, a
/// heartbeat or a comment), and without a way to declare this, the completeness check
/// (`records in = events out + declared skips`) would fail every one of them and people would switch it
/// off.
///
/// In place of an event, the translation writes a marker:
///
/// ```xml
/// <Skipped xmlns="learningflow:skips" reason="header line"/>
/// ```
///
/// It is **data, not a side effect**, which is why it is used rather than `xsl:message`. In Stroom, a
/// message whose text is not wrapped in a severity element is logged as an `ERROR`, and an `ERROR` drops
/// records from the output, which is the very fault the completeness check exists to catch. A marker
/// written wrongly simply does not count, and nothing is lost.
///
/// The marker never leaves the module: it is counted beside the events, ignored by the Schema-valid
/// check, and dropped before the writer, so nothing downstream sees it.
///
/// A second marker, in the same namespace, says the opposite: that a record holds something the
/// translation was **not** learned for, such as a code no row of a mapping's table matches:
///
/// ```xml
/// <Unexpected xmlns="learningflow:skips" reason="authAction: no row for &quot;CONNECT&quot;"/>
/// ```
///
/// A skip describes a record the sample showed, so it is expected and quiet. An unexpected record is a
/// guess the translation refuses to make: while serving, it falls short of the bar like a record that
/// failed a gate, which holds the stream and starts relearning with the record in the sample
/// ([#unexpectedVerdict]). It is neither an event nor a skip, so a learning run whose own sample reaches
/// one fails the completeness check.
///
/// **It is a gap in the completeness check that the model controls**, and there is deliberately no limit
/// on how much of a stream may be skipped. The count is shown instead (in the conversation, on the
/// Learning Status tab and beside the event count on the stream's output row), so that a person approving
/// a draft reads "312 events, 4 skipped" and judges for themselves.
public final class DeclaredSkips {

    /// The marker's namespace. It has its own namespace so that it cannot collide with a target schema's
    /// elements, and so that the Schema-valid check can tell it apart from an event without knowing the
    /// schema.
    public static final String NAMESPACE = "learningflow:skips";
    /// The marker element's local name.
    public static final String ELEMENT = "Skipped";
    /// The attribute holding why the record was skipped, as free text.
    public static final String REASON = "reason";

    /// The marker as the prompt describes it and messages quote it.
    public static final String MARKUP = "<" + ELEMENT + " xmlns=\"" + NAMESPACE + "\" reason=\"...\"/>";
    /// The local name of the marker for a record the translation was not learned for.
    public static final String UNEXPECTED = "Unexpected";

    private static final ElementId UNEXPECTED_ID = new ElementId(UNEXPECTED);
    private static final String UNEXPECTED_PREFIX = "The record holds something the translation was not "
                                                    + "learned for: ";
    private static final String UNEXPECTED_ADVICE = ". It is in the sample now: describe it (in a mapping, a row "
                                                    + "for the value or a kind for the record; in a stylesheet, "
                                                    + "what the value means) and keep what already worked as it is.";

    private DeclaredSkips() {
    }

    /// Whether an element is a declared skip marker.
    ///
    /// @param uri       An element's namespace, which may be null or empty.
    /// @param localName Its local name.
    /// @return Whether it is a declared skip.
    public static boolean isMarker(final String uri, final String localName) {
        return NAMESPACE.equals(uri) && ELEMENT.equals(localName);
    }

    /// Whether an element is the marker for a record the translation was not learned for.
    ///
    /// @param uri       An element's namespace, which may be null or empty.
    /// @param localName Its local name.
    /// @return Whether it is an unexpected-record marker.
    public static boolean isUnexpected(final String uri, final String localName) {
        return NAMESPACE.equals(uri) && UNEXPECTED.equals(localName);
    }

    /// The verdict on a record the translation marked unexpected: a failed gate, whatever the document's
    /// checks are, so that serving holds the stream and relearns. It is built here rather than by a scorer
    /// because there is nothing to score: the translation itself said it cannot translate the record.
    ///
    /// @param index  The record's zero-based index, in output order.
    /// @param reason The reason the marker gave, or null where it gave none.
    /// @return The verdict.
    public static Verdict unexpectedVerdict(final int index, final String reason) {
        final String message = UNEXPECTED_PREFIX + (reason == null
                ? "it gave no reason"
                : reason) + UNEXPECTED_ADVICE;
        final Score score = new Score(Check.UNSEEN, 0.0,
                List.of(new StoredError(Severity.ERROR, null, UNEXPECTED_ID, message)), Set.of(index));
        return Verdict.of(List.of(new Judgement(CheckSetting.of(Check.UNSEEN, CheckState.GATE), score)));
    }

    /// Reads why a verdict failed, where it is the verdict on a record marked unexpected.
    ///
    /// @param verdict A verdict.
    /// @return The marker's message, or empty where the verdict is not on an unexpected record.
    public static Optional<String> unexpectedReason(final Verdict verdict) {
        return verdict.judgements().stream()
                .flatMap(judgement -> judgement.score().diagnostics().stream())
                .filter(diagnostic -> UNEXPECTED_ID.equals(diagnostic.getElementId()))
                .map(StoredError::getMessage)
                .findFirst();
    }

    /// Gets the reason a marker gives for skipping the record.
    ///
    /// @param attributes The marker's attributes.
    /// @return The reason given, or null where none was.
    public static String reason(final Attributes attributes) {
        final String reason = attributes.getValue(REASON);
        return reason == null || reason.isBlank()
                ? null
                : reason.strip();
    }

    /// Creates a handler that passes everything on except the markers (skips and unexpected records alike),
    /// which it drops along with anything inside them. This keeps the markers away from the Schema-valid
    /// check and from the writer.
    ///
    /// @param downstream Where everything else goes.
    /// @return The handler to feed.
    public static ContentHandler stripping(final ContentHandler downstream) {
        return new Stripper(downstream);
    }


    // --------------------------------------------------------------------------------


    /// Forwards a document with the skip markers removed. A marker should be an empty element, but the
    /// depth is tracked rather than assumed, so that anything written inside one is removed with it.
    private static final class Stripper implements ContentHandler {

        private final ContentHandler downstream;
        /// The prefixes whose mappings were dropped, so that the matching end is dropped too. Passing on
        /// a start without its end, or the other way round, would leave the downstream's namespace stack
        /// out of step, and the elements after the first marker would lose their namespace.
        private final Deque<String> dropped = new ArrayDeque<>();
        private int skipping;

        private Stripper(final ContentHandler downstream) {
            this.downstream = downstream;
        }

        @Override
        public void setDocumentLocator(final Locator locator) {
            downstream.setDocumentLocator(locator);
        }

        @Override
        public void startDocument() throws SAXException {
            downstream.startDocument();
        }

        @Override
        public void endDocument() throws SAXException {
            downstream.endDocument();
        }

        @Override
        public void startPrefixMapping(final String prefix, final String uri) throws SAXException {
            if (skipping > 0 || NAMESPACE.equals(uri)) {
                dropped.addLast(prefix);
                return;
            }
            downstream.startPrefixMapping(prefix, uri);
        }

        @Override
        public void endPrefixMapping(final String prefix) throws SAXException {
            if (dropped.removeLastOccurrence(prefix)) {
                return;
            }
            downstream.endPrefixMapping(prefix);
        }

        @Override
        public void startElement(final String uri,
                                 final String localName,
                                 final String qName,
                                 final Attributes attributes) throws SAXException {
            if (skipping > 0 || NAMESPACE.equals(uri)) {
                skipping++;
                return;
            }
            downstream.startElement(uri, localName, qName, attributes);
        }

        @Override
        public void endElement(final String uri, final String localName, final String qName) throws SAXException {
            if (skipping > 0) {
                skipping--;
                return;
            }
            downstream.endElement(uri, localName, qName);
        }

        @Override
        public void characters(final char[] ch, final int start, final int length) throws SAXException {
            if (skipping == 0) {
                downstream.characters(ch, start, length);
            }
        }

        @Override
        public void ignorableWhitespace(final char[] ch, final int start, final int length) throws SAXException {
            if (skipping == 0) {
                downstream.ignorableWhitespace(ch, start, length);
            }
        }

        @Override
        public void processingInstruction(final String target, final String data) throws SAXException {
            if (skipping == 0) {
                downstream.processingInstruction(target, data);
            }
        }

        @Override
        public void skippedEntity(final String name) throws SAXException {
            if (skipping == 0) {
                downstream.skippedEntity(name);
            }
        }
    }
}
