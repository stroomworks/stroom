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

package stroom.learningflow.learning;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests telling a candidate's output for a marked record from what the person marked as wrong.
class TestFlaggedRecord {

    private static final String MARKED = "<Events>\n  <Event>\n    <Action>Logoff</Action>\n  </Event>\n</Events>";

    @Test
    void whitespaceBetweenElementsIsNoChange() {
        final FlaggedRecord flagged = new FlaggedRecord(7, "<records/>", MARKED);

        assertThat(flagged.unchangedBy("<Events><Event><Action>Logoff</Action></Event></Events>"))
                .describedAs("indentation says nothing an event means")
                .isTrue();
        assertThat(flagged.unchangedBy("  " + MARKED + "\n")).isTrue();
    }

    @Test
    void anyOtherDifferenceIsAChange() {
        final FlaggedRecord flagged = new FlaggedRecord(7, "<records/>", MARKED);

        assertThat(flagged.unchangedBy("<Events><Event><Action>Logon</Action></Event></Events>")).isFalse();
        assertThat(flagged.unchangedBy("<Events><Event><Action> Logoff</Action></Event></Events>"))
                .describedAs("whitespace inside a value is part of the value")
                .isFalse();
        assertThat(flagged.unchangedBy(null))
                .describedAs("writing nothing for a record that had an event is a change")
                .isFalse();
    }

    @Test
    void nothingWrittenIsUnchangedByNothingWritten() {
        final FlaggedRecord flagged = new FlaggedRecord(7, "<records/>", null);

        assertThat(flagged.unchangedBy(null)).isTrue();
        assertThat(flagged.unchangedBy("")).isTrue();
        assertThat(flagged.unchangedBy("<Events/>")).isFalse();
    }
}
