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

import net.sf.saxon.dom.NodeOverNodeInfo;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmNodeKind;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/// A changeable copy of one record, as a DOM, holding the record and its ancestors (without their other
/// children). A change then costs a copy of the record rather than of the whole document. Records are
/// translated on their own, without their neighbours, so leaving the neighbours out changes nothing a
/// mapping reads.
///
/// @param document The copy.
/// @param record   The record's element in the copy.
/// @param depth    How many ancestors the record has in the copy.
record RecordCopy(Document document, Element record, int depth) {

    /// @param record A record, as [MappingProbe#records] found it.
    /// @return A copy of it.
    static RecordCopy of(final XdmNode record) {
        final Document document = newDocument();
        final List<XdmNode> ancestors = new ArrayList<>();
        for (XdmNode parent = record.getParent();
                parent != null && parent.getNodeKind() == XdmNodeKind.ELEMENT;
                parent = parent.getParent()) {
            ancestors.addFirst(parent);
        }
        Node at = document;
        for (final XdmNode ancestor : ancestors) {
            at = at.appendChild(document.importNode(NodeOverNodeInfo.wrap(ancestor.getUnderlyingNode()), false));
        }
        final Element copied = (Element) document.importNode(NodeOverNodeInfo.wrap(record.getUnderlyingNode()), true);
        at.appendChild(copied);
        return new RecordCopy(document, copied, ancestors.size());
    }

    /// @param probe The probe that will read the record.
    /// @return The record, read into Saxon as it now is.
    XdmNode read(final MappingProbe probe) {
        XdmNode node = probe.build(document);
        for (int i = 0; i <= depth; i++) {
            node = firstElement(node);
        }
        return node;
    }

    private static XdmNode firstElement(final XdmNode node) {
        for (final XdmNode child : node.children()) {
            if (child.getNodeKind() == XdmNodeKind.ELEMENT) {
                return child;
            }
        }
        throw new IllegalStateException("The copied record has lost an element");
    }

    private static Document newDocument() {
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().newDocument();
        } catch (final ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
    }
}
