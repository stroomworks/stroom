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

package stroom.learningflow.scenario;

import stroom.learningflow.learning.Exchange;
import stroom.learningflow.learning.FlowExamples;
import stroom.learningflow.learning.Question;
import stroom.learningflow.learning.QuestionText;
import stroom.learningflow.learning.Sample;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.FlowExample;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.StepOutcome;
import stroom.learningflow.shared.TransformLanguage;
import stroom.learningflow.stage.Decision.Promoted;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.StageRun;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests learning the fixed-width sign-on log where the Learning Flow asks for a mapping rather than a
/// stylesheet.
///
/// The model's first mapping hides a decision in a value, an `if` that turns any action into a logon, and is
/// refused with the reason, before anything is run. Its second puts the decision in a table with a stated
/// `otherwise`, compiles, and is promoted. What is drafted and served is the stylesheet the mapping compiled
/// to, which makes the same events as the reference and holds the mapping it was compiled from.
class TestScenario66LearnsWithAMapping {

    private static final String SIX = Scenarios.resource("fixed-width.ds3.xml");
    private static final String XSLT = Scenarios.resource("fixed-width.xsl");
    private static final String LOG = Scenarios.resource("fixed-width.log");
    /// The hand-written fixed-width mapping.
    private static final String MAPPING = resource("/stroom/learningflow/mapping/fixed-width.mapping.json");
    /// The same mapping, with the action's table bypassed by a decision written into a value.
    private static final String HIDDEN_DECISION = MAPPING.replace("\"$authAction\"",
            "\"if ($action = 'LOGOFF') then 'Logoff' else 'Logon'\"");

    private static LearningFlowDoc doc() {
        return Scenarios.document()
                .uuid("doc-66")
                .name("mainframe-sign-on-mapped")
                .learningMode(LearningMode.AUTOMATIC)
                .flow(FlowExamples.flow(FlowExample.DIRECT))
                .allowedElements(List.of("DSParser", "XSLTFilter"))
                .minRecordsToLearn(5)
                .transformLanguage(TransformLanguage.MAPPING)
                .targetSchema(Scenarios.eventLoggingSchemaRef())
                .build();
    }

    @Test
    void scenario66AMappingThatHidesADecisionIsRefusedAndOneThatStatesItIsPromoted() {
        final Scenarios scenarios = new Scenarios();
        final Script script = scenarios.script(SIX, XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser").withoutFeedback())
                .reply(Scenarios.fenced(SIX))
                .expect(QuestionMatcher.configuration("XSLTFilter").withoutFeedback())
                .reply(Scenarios.fenced(HIDDEN_DECISION))
                .expect(QuestionMatcher.configuration("XSLTFilter")
                        .withFeedbackMentioning("Put the decision in a table")
                        .withPreviousConfiguration(HIDDEN_DECISION))
                .reply(Scenarios.fenced(MAPPING));

        final StageRun run = scenarios.process(script, doc(),
                new Input(1, "MAINFRAME-SIGNON", "Raw Events", Map.of(), LOG)).learned();

        assertThat(run.decision()).describedAs(run.decision().toString()).isInstanceOf(Promoted.class);
        script.verifyExhausted();
        final List<Exchange> transform = run.transcript().stream()
                .filter(exchange -> exchange.reply().contains("\"tables\""))
                .toList();
        assertThat(transform).extracting(Exchange::outcome)
                .containsExactly(StepOutcome.REFUSED, StepOutcome.PASSED);
        assertThat(events(run.output())).hasSize(30);
        assertThat(run.output()).contains("<Action>Logon</Action>").contains("<Action>Logoff</Action>")
                .doesNotContain("Skipped");
    }

    /// The reviewing model is shown the mapping as it was written, not the stylesheet it compiled to, and is
    /// told what it is reading.
    @Test
    void scenario66TheReviewIsShownTheMapping() {
        final Scenarios scenarios = new Scenarios();
        final Script script = scenarios.script(SIX, XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(SIX))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(MAPPING))
                .expect(QuestionMatcher.review(1)).reply("""
                        {"verdict": "pass", "summary": "", "objections": []}""");
        final LearningFlowDoc doc = doc().copy()
                .checks(Scenarios.withReview(doc().getChecks(), CheckState.ADVICE))
                .build();

        scenarios.process(script, doc, new Input(1, "MAINFRAME-SIGNON", "Raw Events", Map.of(), LOG));

        script.verifyExhausted();
        assertThat(script.asked()).filteredOn(Question.Review.class::isInstance)
                .singleElement()
                .satisfies(question -> {
                    final Question.Review review = (Question.Review) question;
                    assertThat(review.language()).isEqualTo("a mapping, which Stroom compiles into a stylesheet");
                    assertThat(review.translation()).contains("\"tables\"").doesNotContain("xsl:stylesheet");
                });
    }

    /// Under "agree the events first", the targets are agreed before the transform is asked for, and the
    /// fidelity gate holds the events the compiled mapping makes to them, as it holds a stylesheet's.
    @Test
    void scenario66AMappingIsHeldToTheAgreedTargets() {
        final Scenarios scenarios = new Scenarios();
        final Script script = scenarios.script(SIX, XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser").withTargets(2)).reply(Scenarios.fenced(SIX))
                .expect(QuestionMatcher.configuration("XSLTFilter").withTargets(2)).reply(Scenarios.fenced(MAPPING));
        final LearningFlowDoc doc = doc().copy().flow(FlowExamples.flow(FlowExample.TARGET_FIRST)).build();

        final StageRun run = scenarios.process(script, doc,
                new Input(1, "MAINFRAME-SIGNON", "Raw Events", Map.of(), LOG)).learned();

        assertThat(run.decision()).describedAs(run.decision().toString()).isInstanceOf(Promoted.class);
        script.verifyExhausted();
        assertThat(events(run.output())).hasSize(30);
    }

    /// A mapping whose events differ from the agreed targets falls short of fidelity, and is told so.
    @Test
    void scenario66AMappingThatDiffersFromTheTargetsFallsShort() {
        final String renamed = MAPPING.replace("'Sign-on log'", "'Mainframe sign-on log'");
        final Scenarios scenarios = new Scenarios();
        final Script script = scenarios.script(SIX, XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser").withTargets(2)).reply(Scenarios.fenced(SIX))
                .expect(QuestionMatcher.configuration("XSLTFilter").withTargets(2)).reply(Scenarios.fenced(renamed))
                .expect(QuestionMatcher.configuration("XSLTFilter").withTargets(2)
                        .withPreviousConfiguration(renamed))
                .reply(Scenarios.fenced(MAPPING));
        final LearningFlowDoc doc = doc().copy().flow(FlowExamples.flow(FlowExample.TARGET_FIRST)).build();

        final StageRun run = scenarios.process(script, doc,
                new Input(1, "MAINFRAME-SIGNON", "Raw Events", Map.of(), LOG)).learned();

        assertThat(run.decision()).describedAs(run.decision().toString()).isInstanceOf(Promoted.class);
        script.verifyExhausted();
        assertThat(run.transcript().stream().filter(exchange -> exchange.reply().contains("\"tables\"")))
                .extracting(Exchange::outcome)
                .containsExactly(StepOutcome.FIDELITY_SHORT, StepOutcome.PASSED);
    }

    @Test
    void theTransformQuestionAsksForAMappingAndDescribesTheLanguage() {
        final String question = QuestionText.of(doc()).render(new Question.Configuration("XSLTFilter", "XSLT",
                Sample.of("line one"), "<records/>", null, null, List.of(), false, null, List.of(), false,
                List.of()));

        assertThat(question).startsWith("Write a mapping for the XSLTFilter element")
                .contains("Stroom holds the stream and relearns with that record")
                .contains("Reply with the mapping as one JSON object");
    }

    @Test
    void theParserQuestionIsTheSameAsEver() {
        final String question = QuestionText.of(doc()).render(new Question.Configuration("DSParser",
                "TextConverter", Sample.of("line one"), "line one", null, null, List.of(), false, null, List.of(),
                false, List.of()));

        assertThat(question).doesNotContain("Write a mapping").doesNotContain("\"otherwise\"");
    }

    private static List<String> events(final String output) {
        final Matcher matcher = Pattern.compile("<Event>").matcher(output);
        final List<String> found = new ArrayList<>();
        while (matcher.find()) {
            found.add(matcher.group());
        }
        return found;
    }

    private static String resource(final String name) {
        try (InputStream in = TestScenario66LearnsWithAMapping.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("No resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
