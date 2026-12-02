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

import edu.ycp.cs.dh.acegwt.client.ace.AceEditorMode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TestTurnAnswerEditorController {

    @Test
    void aMappingIsShownAsJson() {
        assertThat(TurnAnswerEditorController.modeFor("{ \"input\": \"records:2\" }")).isEqualTo(AceEditorMode.JSON);
        assertThat(TurnAnswerEditorController.modeFor("```json\n{ \"input\": \"records:2\" }\n```"))
                .isEqualTo(AceEditorMode.JSON);
    }

    @Test
    void aStylesheetOrParserConfigurationIsShownAsXml() {
        assertThat(TurnAnswerEditorController.modeFor("```xml\n<xsl:stylesheet/>\n```"))
                .isEqualTo(AceEditorMode.XML);
        assertThat(TurnAnswerEditorController.modeFor("<dataSplitter/>")).isEqualTo(AceEditorMode.XML);
    }

    @Test
    void anEmptyOrMissingAnswerIsShownAsXml() {
        assertThat(TurnAnswerEditorController.modeFor(null)).isEqualTo(AceEditorMode.XML);
        assertThat(TurnAnswerEditorController.modeFor("")).isEqualTo(AceEditorMode.XML);
        assertThat(TurnAnswerEditorController.modeFor("```")).isEqualTo(AceEditorMode.XML);
    }
}
