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

package stroom.learningflow.doc;

import stroom.docref.DocRef;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.learning.TargetSchemas;
import stroom.learningflow.shared.LearningFlowResource;
import stroom.learningflow.shared.TargetSchemaLevel;
import stroom.learningflow.shared.TargetSchemaNode;
import stroom.security.api.SecurityContext;
import stroom.security.shared.DocumentPermission;
import stroom.util.shared.PermissionException;
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// The REST resource of the Learning Flow document.
class TestLearningFlowResourceImpl {

    private static final DocRef SCHEMA = new DocRef(XmlSchemaDoc.TYPE, "schema-1");
    private static final String XSD = """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:s="urn:s:1" targetNamespace="urn:s:1">
              <xs:element name="Sightings">
                <xs:complexType><xs:sequence>
                  <xs:element name="Sighting" maxOccurs="unbounded">
                    <xs:complexType><xs:sequence>
                      <xs:element name="When" type="xs:dateTime"/>
                      <xs:element name="Where"><xs:complexType><xs:sequence>
                        <xs:element name="Grid" type="xs:string"/>
                      </xs:sequence></xs:complexType></xs:element>
                    </xs:sequence></xs:complexType>
                  </xs:element>
                </xs:sequence></xs:complexType>
              </xs:element>
            </xs:schema>""";

    @Test
    void everyCallIsAuditedAsWhatItDoes() {
        ResourceAuditing.assertEveryCallIsAudited(LearningFlowResource.class, LearningFlowResourceImpl.class);
    }

    @Test
    void aSchemaPathIsReadFromTheRecordAStepAtATime() {
        final LearningFlowResourceImpl resource = resource(true);

        final TargetSchemaLevel record = resource.targetSchemaChildren(SCHEMA.getUuid(), null);
        final TargetSchemaLevel where = resource.targetSchemaChildren(SCHEMA.getUuid(), " Where/ ");

        assertThat(record.getRecords()).containsExactly("Sighting");
        assertThat(record.getChildren()).extracting(TargetSchemaNode::getName, TargetSchemaNode::isDateTime,
                        TargetSchemaNode::isHolds)
                .containsExactly(tuple("When", true, false),
                        tuple("Where", false, true));
        assertThat(where.getChildren()).extracting(TargetSchemaNode::getName).containsExactly("Grid");
    }

    @Test
    void aSchemaPathIsRefusedToWhoeverMayNotUseTheSchema() {
        final LearningFlowResourceImpl resource = resource(false);

        assertThatThrownBy(() -> resource.targetSchemaChildren(SCHEMA.getUuid(), ""))
                .isInstanceOf(PermissionException.class);
    }

    private static LearningFlowResourceImpl resource(final boolean mayUse) {
        final SecurityContext securityContext = mock(SecurityContext.class);
        when(securityContext.hasDocumentPermission(SCHEMA, DocumentPermission.USE)).thenReturn(mayUse);
        final TargetSchemas targetSchemas = mock(TargetSchemas.class);
        when(targetSchemas.resolve(any())).thenReturn(Optional.of(new TargetSchema(SCHEMA, "sightings", "urn:s:1",
                "file://sightings.xsd", "1", "Sightings", XSD)));
        return new LearningFlowResourceImpl(() -> null, () -> null, () -> targetSchemas, () -> securityContext);
    }
}
