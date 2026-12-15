/*
 * Copyright 2025 Crown Copyright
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

package stroom.planb.impl.pipeline;

import stroom.pathways.shared.otel.trace.AnyValue;
import stroom.pathways.shared.otel.trace.KeyValue;
import stroom.pathways.shared.otel.trace.Span;
import stroom.pathways.shared.otel.trace.SpanEvent;
import stroom.pathways.shared.otel.trace.SpanLink;
import stroom.util.xml.SAXParserFactoryFactory;

import org.junit.jupiter.api.Test;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.StringReader;
import java.util.List;
import javax.xml.parsers.SAXParserFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class TestSpanHandler {

    private static final String SPAN_ATTRIBUTES = """
            <attributes>
              <keyValue><key>door.id</key><stringValue>D-230</stringValue></keyValue>
              <keyValue><key>zone.to</key><stringValue>server-room</stringValue></keyValue>
              <keyValue><key>access.attempts</key><intValue>2</intValue></keyValue>
            </attributes>
            """;

    private static final String EVENTS = """
            <events>
              <event>
                <timeUnixNano>1796110000500000000</timeUnixNano>
                <name>badge.scanned</name>
                <attributes>
                  <keyValue><key>reader.id</key><stringValue>RDR-230-A</stringValue></keyValue>
                </attributes>
              </event>
              <event>
                <timeUnixNano>1796110004000000000</timeUnixNano>
                <name>door.closed</name>
                <attributes/>
              </event>
            </events>
            """;

    @Test
    void testSpanAttributesKeptWithEventAttributes() throws Exception {
        final Span span = parse(SPAN_ATTRIBUTES + EVENTS);

        assertThat(span.getAttributes())
                .extracting(KeyValue::getKey, kv -> value(kv.getValue()))
                .containsExactly(
                        tuple("door.id", "D-230"),
                        tuple("zone.to", "server-room"),
                        tuple("access.attempts", 2L));
    }

    @Test
    void testEventsKeptInOrderWithOwnAttributes() throws Exception {
        final Span span = parse(SPAN_ATTRIBUTES + EVENTS);

        assertThat(span.getName()).isEqualTo("enter Server Room");
        final List<SpanEvent> events = span.getEvents();
        assertThat(events)
                .extracting(SpanEvent::getName, SpanEvent::getTimeUnixNano)
                .containsExactly(
                        tuple("badge.scanned", "1796110000500000000"),
                        tuple("door.closed", "1796110004000000000"));
        assertThat(events.get(0).getAttributes())
                .extracting(KeyValue::getKey, kv -> value(kv.getValue()))
                .containsExactly(tuple("reader.id", "RDR-230-A"));
        assertThat(events.get(1).getAttributes()).isNullOrEmpty();
    }

    @Test
    void testLinkKeptWithoutOverwritingSpanIds() throws Exception {
        final Span span = parse(SPAN_ATTRIBUTES + """
                <links>
                  <link>
                    <traceId>ffffffffffffffffffffffffffffffff</traceId>
                    <spanId>3333333333333333</spanId>
                    <attributes>
                      <keyValue><key>link.reason</key><stringValue>follows</stringValue></keyValue>
                    </attributes>
                  </link>
                </links>
                """);

        assertThat(span.getTraceId()).isEqualTo("5a335ea15713c3f681b0fdc8058faa66");
        assertThat(span.getSpanId()).isEqualTo("1111111111111111");
        assertThat(span.getAttributes()).hasSize(3);
        assertThat(span.getLinks()).hasSize(1);
        final SpanLink link = span.getLinks().get(0);
        assertThat(link.getTraceId()).isEqualTo("ffffffffffffffffffffffffffffffff");
        assertThat(link.getSpanId()).isEqualTo("3333333333333333");
        assertThat(link.getAttributes())
                .extracting(KeyValue::getKey, kv -> value(kv.getValue()))
                .containsExactly(tuple("link.reason", "follows"));
    }

    @Test
    void testIntValueAboveIntegerRange() throws Exception {
        final Span span = parse("""
                <attributes>
                  <keyValue><key>bytes.sent</key><intValue>3000000000</intValue></keyValue>
                </attributes>
                """);

        assertThat(span.getAttributes())
                .extracting(KeyValue::getKey, kv -> kv.getValue().getIntValue())
                .containsExactly(tuple("bytes.sent", 3000000000L));
    }

    private static Object value(final AnyValue anyValue) {
        return anyValue.getStringValue() != null
                ? anyValue.getStringValue()
                : anyValue.getIntValue();
    }

    private static Span parse(final String spanContent) throws Exception {
        final String xml = """
                <span xmlns="plan-b:2">
                  <traceId>5a335ea15713c3f681b0fdc8058faa66</traceId>
                  <spanId>1111111111111111</spanId>
                  <parentSpanId>2222222222222222</parentSpanId>
                  <name>enter Server Room</name>
                  <kind>INTERNAL</kind>
                  <startTimeUnixNano>1796110000000000000</startTimeUnixNano>
                  <endTimeUnixNano>1796111500000000000</endTimeUnixNano>
                """ + spanContent + """
                  <status><code>OK</code></status>
                </span>
                """;
        final SAXParserFactory factory = SAXParserFactoryFactory.newInstance();
        final SpanHandler spanHandler = new SpanHandler();
        factory.newSAXParser().parse(new InputSource(new StringReader(xml)), new SpanContentForwarder(spanHandler));
        return spanHandler.build();
    }

    /**
     * Passes every element inside the root span element to the span handler.
     */
    private static class SpanContentForwarder extends DefaultHandler {

        private final SpanHandler spanHandler;
        private int depth;

        private SpanContentForwarder(final SpanHandler spanHandler) {
            this.spanHandler = spanHandler;
        }

        @Override
        public void startElement(final String uri,
                                 final String localName,
                                 final String qName,
                                 final Attributes atts) {
            if (depth > 0) {
                spanHandler.startElement(uri, localName, qName, atts);
            }
            depth++;
        }

        @Override
        public void endElement(final String uri, final String localName, final String qName) {
            depth--;
            if (depth > 0) {
                spanHandler.endElement(uri, localName, qName);
            }
        }

        @Override
        public void characters(final char[] ch, final int start, final int length) throws SAXException {
            if (depth > 1) {
                spanHandler.characters(ch, start, length);
            }
        }
    }
}
