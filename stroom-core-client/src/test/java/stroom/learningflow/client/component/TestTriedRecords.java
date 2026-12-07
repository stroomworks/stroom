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

package stroom.learningflow.client.component;

import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestTriedRecords {

    private static final MappingPreviewRecord BASE = record(List.of(field("user", "ALICE"), field("result", null)),
            "granted: not in the sample", List.of("action"), Outcome.EVENT);

    @Test
    void onlyTheValuesThatDifferFromTheRecordsAreSent() {
        assertThat(TriedRecords.changes(BASE, List.of(field("user", "ALICE"), field("result", "MAYBE"))))
                .containsExactly(field("result", "MAYBE"));
        assertThat(TriedRecords.changes(BASE, List.of(field("user", "ALICE"), field("result", null))))
                .describedAs("nothing changed")
                .isEmpty();
        assertThat(TriedRecords.changes(BASE, List.of(field("user", "ALICE"), field("result", ""))))
                .describedAs("an empty value is a change from none")
                .containsExactly(field("result", ""));
    }

    @Test
    void theRecordTriedKeepsWhatItsRecordSuggestsAndEveryFieldChanged() {
        final MappingPreviewRecord tried = record(List.of(field("user", "ALICE"), field("result", "MAYBE")), null,
                List.of("result", "action"), Outcome.HELD);

        final MappingPreviewRecord shown = TriedRecords.of(BASE, tried);

        assertThat(shown.getSuggestion()).isEqualTo("granted: not in the sample");
        assertThat(shown.getChanged()).containsExactly("action", "result");
        assertThat(shown.getOutcome()).isEqualTo(Outcome.HELD);
        assertThat(shown.getFields()).isEqualTo(tried.getFields());
    }

    private static MappingPreviewField field(final String name, final String value) {
        return new MappingPreviewField(name, value, null, null);
    }

    private static MappingPreviewRecord record(final List<MappingPreviewField> fields,
                                               final String suggestion,
                                               final List<String> changed,
                                               final Outcome outcome) {
        return new MappingPreviewRecord(1, null, fields, "<record/>", List.of(), null, outcome, null, "<Event/>",
                List.of(), true, suggestion, changed);
    }
}
