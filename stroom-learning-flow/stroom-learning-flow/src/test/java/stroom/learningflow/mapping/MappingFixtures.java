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

import stroom.docref.DocRef;
import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.learning.TargetSchema;
import stroom.xmlschema.shared.XmlSchemaDoc;

/// What the mapping tests share: the event-logging schema the scenario tests are judged against.
final class MappingFixtures {

    /// Event-logging 3.0.0, read from the content pack the scenario tests use.
    static final TargetSchema EVENT_LOGGING = new TargetSchema(
            new DocRef(XmlSchemaDoc.TYPE, "event-logging-3.0.0", "event-logging v3.0.0"), "event-logging v3.0.0",
            TargetSchema.EVENT_LOGGING, "file://event-logging-v3.0.0.xsd", "3.0.0", "Events",
            NodeFixture.eventLoggingSchema());

    /// Event-logging 4.1.0, the version a new Learning Flow document targets, read from the same content pack.
    /// Its `Events` may hold an optional `SharingData` before its `Event`s.
    static final TargetSchema EVENT_LOGGING_4_1_0 = new TargetSchema(
            new DocRef(XmlSchemaDoc.TYPE, "event-logging-4.1.0", "event-logging v4.1.0"), "event-logging v4.1.0",
            TargetSchema.EVENT_LOGGING, "file://event-logging-v4.1.0.xsd", "4.1.0", "Events",
            NodeFixture.eventLogging410Schema());

    private MappingFixtures() {
    }

    /// @return The profile of event-logging 3.0.0.
    static TargetProfile eventLogging() {
        return TargetProfile.of(EVENT_LOGGING).orElseThrow();
    }

    /// @return The profile of event-logging 4.1.0.
    static TargetProfile eventLogging410() {
        return TargetProfile.of(EVENT_LOGGING_4_1_0).orElseThrow();
    }
}
