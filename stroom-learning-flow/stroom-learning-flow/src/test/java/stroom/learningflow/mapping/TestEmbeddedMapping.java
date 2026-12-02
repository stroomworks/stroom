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

import stroom.learningflow.learning.StepResult;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.learningflow.transformation.LearnedStylesheetCheck;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.TemplateTies;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TestEmbeddedMapping {

    private static final String JSON = TestMappingCompiler.FIXED_WIDTH;
    private static final String COMPILED = MappingCompiler.compile(MappingValidator.settled(
            TestMappingCompiler.mapping(), TestMappingCompiler.RECORDS, null),
            MappingFixtures.eventLogging());

    @Test
    void theMappingRoundTripsThroughTheStylesheet() {
        final String stylesheet = EmbeddedMapping.embed(COMPILED, JSON);

        assertThat(EmbeddedMapping.json(stylesheet)).contains(JSON);
        assertThat(EmbeddedMapping.editedByHand(stylesheet)).isFalse();
    }

    @Test
    void markupInTheMappingIsEscapedAndRestored() {
        final String json = JSON.replace("'Production'", "'a < b & c > d'");

        assertThat(EmbeddedMapping.json(EmbeddedMapping.embed(COMPILED, json))).contains(json);
    }

    @Test
    void aStylesheetChangedAfterItWasCompiledIsEditedByHand() {
        final String stylesheet = EmbeddedMapping.embed(COMPILED, JSON).replace("'Logon'", "'Logoff'");

        assertThat(EmbeddedMapping.editedByHand(stylesheet)).isTrue();
        assertThat(EmbeddedMapping.json(stylesheet)).isPresent();
    }

    @Test
    void aStylesheetStoredWithItsTemplateRulesTiedIsNotEditedByHand() {
        // The fragment writer stores every learned stylesheet through TemplateTies.strict, which adds an
        // xsl:mode declaration. That is Stroom's change, not a person's.
        final String embedded = EmbeddedMapping.embed(COMPILED, JSON);
        final String stored = TemplateTies.strict(embedded);
        assertThat(stored).isNotEqualTo(embedded);
        assertThat(EmbeddedMapping.editedByHand(stored)).isFalse();
        assertThat(EmbeddedMapping.editedByHand(stored.replace("</xsl:stylesheet>",
                "<xsl:template match=\"extra\"/></xsl:stylesheet>"))).isTrue();
    }

    @Test
    void aStylesheetWithNoMappingHasNoneAndIsNotSaidToBeEdited() {
        assertThat(EmbeddedMapping.json(COMPILED)).isEmpty();
        assertThat(EmbeddedMapping.editedByHand(COMPILED)).isFalse();
        assertThat(EmbeddedMapping.json(null)).isEmpty();
        assertThat(EmbeddedMapping.editedByHand(null)).isFalse();
    }

    @Test
    void theEmbeddedMappingChangesNothingTheStylesheetDoes() {
        final String stylesheet = EmbeddedMapping.embed(COMPILED, JSON);
        final StreamFacts facts = new StreamFacts(1L, "F", "Raw Events",
                Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of("System", "Mainframe"));
        final String record = TestMappingCompiler.RECORDS.getFirst();

        final StepResult with = new StandInXsltStep(facts).run(stylesheet, record);
        final StepResult without = new StandInXsltStep(facts).run(COMPILED, record);

        assertThat(with.diagnostics()).isEmpty();
        assertThat(with.output()).isEqualTo(without.output());
        assertThat(LearnedStylesheetCheck.refusals(stylesheet, AiXsltAllowList.hardCoded())).isEmpty();
    }
}
