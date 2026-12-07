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

import stroom.learningflow.shared.MappingKeys;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingJsonLines {

    private static final String JSON = """
            {
              "input": "records:2",
              "record": "record",
              "values": {
                "action": "data[@name='action']/@value",
                "result": "data[@name='result']/@value"
              },
              "tables": {
                "granted": {
                  "from": "$result",
                  "rows": {
                    "GRANTED": "true",
                    "DENIED": "false"
                  }
                },
                "verb": { "from": "$action", "rows": { "LOGON": "Logon" } }
              },
              "time": { "from": "data[@name='time']/@value" },
              "event": {
                "EventDetail/Authenticate/Outcome/Success": "$granted"
              },
              "kinds": [
                { "name": "heartbeat", "when": "$action = 'PING'", "skip": "Heartbeats are not events" },
                {
                  "when": "true()",
                  "name": "session",
                  "event": {
                    "EventDetail/Authenticate/Action": "$verb"
                  }
                }
              ]
            }""";

    @Test
    void eachLineIsKeyedByThePartItBelongsTo() {
        final MappingJsonLines lines = MappingJsonLines.of(JSON, TestMappingCompiler.mapping(JSON));

        assertThat(lines.text()).isEqualTo(JSON);
        assertThat(lines.keys()).containsExactly(
                "", "", "", "",
                MappingKeys.value("action"),
                MappingKeys.value("result"),
                "",
                "",
                MappingKeys.table("granted"),
                MappingKeys.table("granted"),
                MappingKeys.table("granted"),
                MappingKeys.row("granted", "GRANTED"),
                MappingKeys.row("granted", "DENIED"),
                MappingKeys.table("granted"),
                MappingKeys.table("granted"),
                MappingKeys.table("verb"),
                "",
                MappingKeys.TIME,
                "",
                MappingKeys.slot(null, "EventDetail/Authenticate/Outcome/Success"),
                "",
                "",
                MappingKeys.kind("heartbeat"),
                MappingKeys.kind("session"),
                MappingKeys.kind("session"),
                MappingKeys.kind("session"),
                MappingKeys.kind("session"),
                MappingKeys.slot("session", "EventDetail/Authenticate/Action"),
                MappingKeys.kind("session"),
                MappingKeys.kind("session"),
                "",
                "");
    }

    @Test
    void jsonWrittenOnOneLineIsLaidOutAPartALine() {
        final String oneLine = JSON.replaceAll("\\s*\\n\\s*", " ");

        final MappingJsonLines lines = MappingJsonLines.of(oneLine, TestMappingCompiler.mapping(JSON));

        assertThat(lines.text().lines().count()).isGreaterThan(20);
        assertThat(lines.keys()).hasSize((int) lines.text().lines().count())
                .contains(MappingKeys.row("granted", "DENIED"), MappingKeys.slot("session",
                        "EventDetail/Authenticate/Action"));
    }

    @Test
    void jsonThatCantBeReadHasNoKeys() {
        final MappingJsonLines lines = MappingJsonLines.of("{\n  \"values\": {\n", TestMappingCompiler.mapping(JSON));

        assertThat(lines.keys()).isEqualTo(List.of("", "", ""));
        assertThat(MappingJsonLines.of(null, TestMappingCompiler.mapping(JSON)).keys()).isEqualTo(List.of(""));
    }
}
