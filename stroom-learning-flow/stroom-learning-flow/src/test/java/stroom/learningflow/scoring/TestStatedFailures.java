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

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests which records are recognised as saying their action failed, using the forms of failure the logs of
/// runs LF12-11-A, B and C wrote and the gaps check did not recognise.
class TestStatedFailures {

    @Test
    void aResultFieldWithAFailureWordStatesAFailure() {
        assertThat(StatedFailures.in(Map.of("res", "failed"))).contains("res is \"failed\"");
        assertThat(StatedFailures.in(Map.of("outcome", "Failure"))).contains("outcome is \"Failure\"");
        assertThat(StatedFailures.in(Map.of("result", "DENIED"))).contains("result is \"DENIED\"");
    }

    @Test
    void quotesAroundAValueAreIgnored() {
        assertThat(StatedFailures.in(Map.of("res", "failed'"))).contains("res is \"failed\"");
        assertThat(StatedFailures.in(Map.of("res", "\"failed\""))).contains("res is \"failed\"");
    }

    @Test
    void noAndFalseStateAFailureOnlyInAResultField() {
        assertThat(StatedFailures.in(Map.of("success", "no"))).contains("success is \"no\"");
        assertThat(StatedFailures.in(Map.of("success", "false"))).isPresent();
        assertThat(StatedFailures.in(Map.of("answer", "no"))).isEmpty();
        assertThat(StatedFailures.in(Map.of("res", "none"))).isEmpty();
    }

    @Test
    void anHttpStatusOf400OrMoreStatesAFailure() {
        assertThat(StatedFailures.in(Map.of("status", "403"))).contains("status is \"403\"");
        assertThat(StatedFailures.in(Map.of("sc-status", "500"))).isPresent();
        assertThat(StatedFailures.in(Map.of("status", "200"))).isEmpty();
        assertThat(StatedFailures.in(Map.of("status", "304"))).isEmpty();
        assertThat(StatedFailures.in(Map.of("bytes", "404"))).isEmpty();
    }

    @Test
    void aMessageThatSaysAFailureStatesOne() {
        assertThat(StatedFailures.in(Map.of("message", "Failed password for root from 10.0.0.5 port 22 ssh2")))
                .contains("message is \"Failed password for root from 10.0.0.5 p…\"");
        assertThat(StatedFailures.in(Map.of("message",
                "pam_unix(sshd:auth): authentication failure; logname= uid=0"))).isPresent();
        assertThat(StatedFailures.in(Map.of("keywords", "Audit Failure"))).isPresent();
        assertThat(StatedFailures.in(Map.of("message", "Accepted password for alice"))).isEmpty();
    }

    @Test
    void theFirstFieldThatStatesAFailureIsNamed() {
        final Map<String, String> fields = new LinkedHashMap<>();
        fields.put("user", "bob");
        fields.put("status", "401");
        fields.put("result", "denied");

        assertThat(StatedFailures.in(fields)).contains("status is \"401\"");
    }

    @Test
    void aRecordWithNoFailureStatesNone() {
        final Map<String, String> fields = new LinkedHashMap<>();
        fields.put("user", "alice");
        fields.put("res", "success");
        fields.put("note", null);

        assertThat(StatedFailures.in(fields)).isEmpty();
    }

    @Test
    void aResultFieldIsKnownByItsName() {
        assertThat(StatedFailures.isResult("res")).isTrue();
        assertThat(StatedFailures.isResult("Outcome")).isTrue();
        assertThat(StatedFailures.isResult("auth_result")).isTrue();
        assertThat(StatedFailures.isResult("user")).isFalse();
        assertThat(StatedFailures.isResult(null)).isFalse();
    }
}
