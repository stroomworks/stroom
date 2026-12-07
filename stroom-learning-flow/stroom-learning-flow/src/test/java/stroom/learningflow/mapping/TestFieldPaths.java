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

import stroom.learningflow.scoring.ConfinedXml;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestFieldPaths {

    @Test
    void aDataSplitterFieldIsNamedByItsName() {
        final Map<String, String> fields = fields("""
                <record xmlns="records:2">
                  <data name="time" value="20260921091500"/>
                  <data name="user" value="ALICE"/>
                  <data name="message">Signed on</data>
                  <data name="outer" value="1"><data name="inner" value="2"/></data>
                </record>""", Mapping.InputKind.RECORDS);

        assertThat(fields).containsExactly(
                Map.entry("time", "20260921091500"),
                Map.entry("user", "ALICE"),
                Map.entry("message", "Signed on"),
                Map.entry("outer", "1"),
                Map.entry("outer/inner", "2"));
    }

    @Test
    void aDataSplitterFieldNamedTwiceIsNumbered() {
        assertThat(fields("""
                <record xmlns="records:2"><data name="ip" value="a"/><data name="ip" value="b"/></record>""",
                Mapping.InputKind.RECORDS).keySet())
                .containsExactly("ip[1]", "ip[2]");
    }

    @Test
    void aJsonFieldIsNamedByItsKeys() {
        final Map<String, String> fields = fields("""
                <map xmlns="http://www.w3.org/2005/xpath-functions">
                  <string key="user">alice</string>
                  <map key="client"><string key="ip">10.0.2.10</string><number key="port">40000</number></map>
                  <array key="tags"><string>a</string><string>b</string></array>
                  <array key="hops"><map><string key="host">h1</string></map></array>
                  <string key="empty"/>
                  <null key="nothing"/>
                  <map key="none"/>
                </map>""", Mapping.InputKind.JSON);

        assertThat(fields).containsExactly(
                Map.entry("user", "alice"),
                Map.entry("client/ip", "10.0.2.10"),
                Map.entry("client/port", "40000"),
                Map.entry("tags[1]", "a"),
                Map.entry("tags[2]", "b"),
                Map.entry("hops[1]/host", "h1"),
                Map.entry("empty", ""));
    }

    @Test
    void anXmlFieldKeepsTheAttributeThatTellsSiblingsApart() {
        final Map<String, String> fields = fields("""
                <Event xmlns="http://schemas.microsoft.com/win/2004/08/events/event">
                  <System>
                    <EventID Qualifiers="0">4624</EventID>
                    <TimeCreated SystemTime="2026-09-21T09:15:00Z"/>
                    <Security/>
                  </System>
                  <EventData>
                    <Data Name="TargetUserName">alice</Data>
                    <Data Name="LogonType">2</Data>
                  </EventData>
                </Event>""", Mapping.InputKind.XML);

        assertThat(fields).containsExactly(
                Map.entry("System/EventID/@Qualifiers", "0"),
                Map.entry("System/EventID", "4624"),
                Map.entry("System/TimeCreated/@SystemTime", "2026-09-21T09:15:00Z"),
                Map.entry("System/Security", ""),
                Map.entry("EventData/Data[@Name='TargetUserName']", "alice"),
                Map.entry("EventData/Data[@Name='LogonType']", "2"));
    }

    @Test
    void xmlSiblingsNothingTellsApartAreNumbered() {
        assertThat(fields("<r><ip>a</ip><ip>b</ip><h n='x'>1</h><h n='x'>2</h></r>", Mapping.InputKind.XML).keySet())
                .containsExactly("ip[1]", "ip[2]", "h[1]/@n", "h[1]", "h[2]/@n", "h[2]");
    }

    @Test
    void aRecordThatIsOnlyTextIsOneField() {
        assertThat(fields("<line>a b c</line>", Mapping.InputKind.XML)).containsExactly(Map.entry("text()", "a b c"));
    }

    @Test
    void aFieldCanBeChanged() throws Exception {
        final Element record = ConfinedXml.document("""
                <record xmlns="records:2"><data name="user" value="ALICE"/><data name="m">x</data></record>""")
                .getDocumentElement();
        final List<FieldPaths.Field> fields = FieldPaths.of(record, Mapping.InputKind.RECORDS);

        fields.get(0).set("BOB");
        fields.get(1).set("y");

        assertThat(fields).extracting(FieldPaths.Field::value).containsExactly("BOB", "y");
        assertThat(record.getFirstChild().getAttributes().getNamedItem("value").getNodeValue()).isEqualTo("BOB");
    }

    @Test
    void aRecordAndAKindAreNeeded() {
        assertThatThrownBy(() -> FieldPaths.of(null, Mapping.InputKind.XML)).isInstanceOf(NullPointerException.class);
    }

    private static Map<String, String> fields(final String xml, final Mapping.InputKind kind) {
        try {
            final Element record = ConfinedXml.document(xml).getDocumentElement();
            final Map<String, String> fields = new LinkedHashMap<>();
            FieldPaths.of(record, kind).forEach(field -> fields.put(field.name(), field.value()));
            return fields;
        } catch (final Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
