/*
 * Copyright 2016-2026 Crown Copyright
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

import stroom.docref.DocRef;
import stroom.learningflow.extraction.DataSplitterStep;
import stroom.learningflow.extraction.ExtractionCorpus;
import stroom.learningflow.extraction.ExtractionCorpus.Failing;
import stroom.learningflow.extraction.ExtractionCorpus.Golden;
import stroom.learningflow.extraction.JsonStep;
import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.learning.Outcome.Abandoned;
import stroom.learningflow.learning.Outcome.Learned;
import stroom.learningflow.learning.Question.Chain;
import stroom.learningflow.learning.Question.Configuration;
import stroom.learningflow.scenario.Scenarios;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.scoring.CompileScorer;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.scoring.Scorecard;
import stroom.learningflow.scoring.Scorer;
import stroom.learningflow.scoring.YieldScorer;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.ConfigureRole;
import stroom.learningflow.shared.FlowExample;
import stroom.learningflow.shared.FlowExit;
import stroom.learningflow.shared.FlowStep;
import stroom.learningflow.shared.LearningFlow;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.QuestionKind;
import stroom.learningflow.shared.ScorerParameters;
import stroom.learningflow.shared.StepOutcome;
import stroom.learningflow.shared.Transition;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.meta.shared.MetaFields;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the learning conversation end to end against a simulated model.
///
/// The conversation asks the model first for the chain of elements, then for each element's configuration,
/// showing it the real output of the element before. These tests use a Learning Flow document, a sample from the
/// `TestDS3` corpus, and canned replies carrying the corpus's own Data Splitter configuration and a stylesheet
/// that turns its records into `event-logging:3` events. They assert the order and content of the questions,
/// which is the behaviour being designed, and the translation that comes out at the end.
class TestConversation {

    private static final NodeFixture FIXTURE = new NodeFixture();
    private static final Golden CSV = golden("001_csv_with_header");
    private static final Failing BAD_CSV = failing("008_invalid_xml_FAIL");
    private static final String XSLT = Scenarios.resource("csv-logon.xsl");
    /// JSON lines, one record a line, and a stylesheet that makes one event of each.
    private static final String JSON_LINES = Scenarios.resource("records.jsonl");
    private static final String JSON_XSLT = Scenarios.resource("records.xsl");
    private static final String EXPECTED_EVENTS = Scenarios.resource("csv-logon.events.xml");
    /// A failed logon as the Data Splitter cuts it, which csv-logon.xsl translates as a logoff.
    private static final String FAILED_LOGON = """
            <records xmlns="records:2"><record>\
            <data name="dt" value="2020-06-17T08:15:00.000Z"/><data name="who" value="amy"/>\
            <data name="where" value="office"/><data name="what" value="failed"/>\
            </record></records>""";
    /// csv-logon.xsl, translating a failed logon as a logon rather than a logoff.
    private static final String FAILED_IS_A_LOGON = XSLT.replace("<xsl:otherwise>Logoff</xsl:otherwise>",
            "<xsl:when test=\"data[@name='what']/@value = 'failed'\">Logon</xsl:when>"
            + "<xsl:otherwise>Logoff</xsl:otherwise>");
    /// A stylesheet that writes no event.
    private static final String NO_EVENTS = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="2.0">
              <xsl:template match="/"><Events xmlns="event-logging:3"/></xsl:template>
            </xsl:stylesheet>""";
    /// The sample as the stage would build it: the stream's text plus its feed and type.
    private static final Sample SAMPLE = Sample.of(CSV.input(), "DOOR-ACCESS", "Raw Events");

    /// Creates a conversation whose scorecard is only the compile gate, so a step passes as long as it compiles
    /// and runs. Scoring is covered by its own tests and by the scenario tests.
    private static Conversation conversation(final Advisor advisor) {
        // These tests are about the conversation's mechanics (the chain, re-asking, refusals and budgets), so
        // they use the Direct example's steps. The split and target questions have their own tests.
        return new Conversation(advisor, List.of(new DataSplitterStep(FIXTURE.compiler()), new StandInXsltStep()),
                Scorecard.of(List.of(CheckSetting.of(Check.COMPILE, CheckState.GATE)),
                        List.of(new CompileScorer())), Clock.systemUTC());
    }

    /// A conversation whose transform must write one event per record, so a transform writing none falls short
    /// on the yield gate with the same score each time.
    private static Conversation yieldGated(final Advisor advisor) {
        return new Conversation(advisor, List.of(new DataSplitterStep(FIXTURE.compiler()), new StandInXsltStep()),
                Scorecard.of(List.of(CheckSetting.of(Check.COMPILE, CheckState.GATE),
                                new CheckSetting(Check.YIELD, CheckState.GATE, 0.9, null)),
                        List.of(new CompileScorer(), new YieldScorer())), Clock.systemUTC());
    }

    /// A model that chooses the CSV chain and parser, then answers with the same stylesheet, numbered in a comment
    /// so that each candidate differs, six times: five transform candidates and the exhaustion step.
    private static CannedAdvisor numberedTransforms() {
        return new CannedAdvisor(Stream.concat(
                Stream.of("DSParser -> XSLTFilter", CannedAdvisor.fenced(CSV.configuration())),
                IntStream.rangeClosed(1, 6).mapToObj(i -> CannedAdvisor.fenced(XSLT + "<!-- " + i + " -->"))
        ).toArray(String[]::new));
    }

    /// A conversation whose transform is judged by a stand-in for one check, gated at 0.9, that scores every
    /// candidate the same and says either the same words each time or words naming the candidate.
    private static Conversation standInGated(final Advisor advisor,
                                             final Check check,
                                             final double score,
                                             final boolean differently) {
        final Scorer standIn = new Scorer() {
            @Override
            public Check type() {
                return check;
            }

            @Override
            public Optional<Score> score(final ScorerParameters parameters,
                                         final Attempted step,
                                         final TargetSchema target) {
                if (step.parser()) {
                    return Optional.empty();
                }
                final String fault = differently
                        ? "Fault in " + step.configuration().strip().substring(step.configuration().strip()
                        .lastIndexOf("<!--"))
                        : "The same fault";
                return Optional.of(new Score(check, score, List.of(new StoredError(Severity.ERROR, null,
                        new ElementId("StandIn"), fault))));
            }
        };
        return new Conversation(advisor, List.of(new DataSplitterStep(FIXTURE.compiler()), new StandInXsltStep()),
                Scorecard.of(List.of(CheckSetting.of(Check.COMPILE, CheckState.GATE),
                                new CheckSetting(check, CheckState.GATE, 0.9, null)),
                        List.of(new CompileScorer(), standIn)), Clock.systemUTC());
    }

    /// A conversation over JSON whose transform must write one event per record, as Strict's yield gate asks.
    private static Conversation jsonYieldGated(final Advisor advisor) {
        return new Conversation(advisor, List.of(new DataSplitterStep(FIXTURE.compiler()), new JsonStep(),
                new StandInXsltStep()),
                Scorecard.of(List.of(CheckSetting.of(Check.COMPILE, CheckState.GATE),
                                new CheckSetting(Check.YIELD, CheckState.GATE, 0.9, null)),
                        List.of(new CompileScorer(), new YieldScorer())), Clock.systemUTC());
    }

    /// A flow whose transform has the given candidates and, when they are spent, goes to an exhaustion step of
    /// one candidate.
    private static LearningFlowDoc exhaustible(final int candidates) {
        return policy().copy()
                .flow(new LearningFlow(List.of(
                        FlowStep.of(QuestionKind.CHAIN),
                        FlowStep.builder(QuestionKind.CONFIGURE).role(ConfigureRole.PARSER).build(),
                        FlowStep.builder(QuestionKind.CONFIGURE)
                                .role(ConfigureRole.TRANSFORM)
                                .candidates(candidates)
                                .whenSpentGoTo("admit")
                                .build(),
                        FlowStep.builder(QuestionKind.ADMIT).candidates(1).build()), null, null))
                .build();
    }

    private static LearningFlowDoc policy() {
        // A document built here has no steps of its own, so it is given the Direct example's steps.
        return LearningFlowDoc.builder()
                .uuid("policy-1")
                .name("csv-logon")
                .flow(FlowExamples.flow(FlowExample.DIRECT))
                .build();
    }

    /// A clock that jumps forward by a set amount every time it is read, so a question can be made to take as
    /// long as a test needs.
    private static Clock ticking(final long stepMs) {
        return new Clock() {
            private long now;

            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(final ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                now += stepMs;
                return Instant.ofEpochMilli(now);
            }
        };
    }

    @Test
    void aTargetThatIsNotEventLoggingHasNoFallbackSoASpentTransformStopsForAPerson() {
        // The fallback writes event-logging's marked Unknown, which another schema does not have. When the
        // fallback is reached for another schema, the run stops for a person instead of asking for markup that
        // cannot conform
        final TargetSchema sightings = new TargetSchema(
                new DocRef(XmlSchemaDoc.TYPE, "schema-1", "sightings v2.4"), "sightings v2.4",
                "urn:sightings:2", "file://sightings-v2.4.xsd", "2.4", "Sightings", null);
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced("<not a stylesheet"));
        final Conversation conversation = new Conversation(model,
                List.of(new DataSplitterStep(FIXTURE.compiler()), new StandInXsltStep()),
                Scorecard.of(List.of(CheckSetting.of(Check.COMPILE, CheckState.GATE)),
                        List.of(new CompileScorer()), sightings), Clock.systemUTC());
        final LearningFlowDoc doc = policy().copy()
                .flow(new LearningFlow(List.of(
                        FlowStep.of(QuestionKind.CHAIN),
                        FlowStep.builder(QuestionKind.CONFIGURE).role(ConfigureRole.PARSER).build(),
                        FlowStep.builder(QuestionKind.CONFIGURE)
                                .role(ConfigureRole.TRANSFORM)
                                .candidates(1)
                                .whenSpentGoTo("admit")
                                .build(),
                        FlowStep.builder(QuestionKind.ADMIT).candidates(1).build()), null, null))
                .build();

        final Outcome outcome = conversation.run(doc, SAMPLE);

        assertThat(outcome).isInstanceOf(Abandoned.class);
        final Abandoned abandoned = (Abandoned) outcome;
        assertThat(abandoned.exit()).isEqualTo(FlowExit.PARK);
        assertThat(abandoned.report().getError())
                .isEqualTo("Couldn't write the transform, and there is no fallback for sightings v2.4.");
        assertThat(abandoned.report().getDetails().getFirst()).contains("has no Unknown to mark a record with");
        assertThat(model.questions()).describedAs("the chain, the parser and the transform; no admission")
                .hasSize(3);
    }

    @Test
    void anAttemptThatOutrunsItsWallClockBudgetIsAbandoned() {
        // The time budget covers the whole conversation. Every read of the clock moves it on a minute, so the
        // check before the first question passes at one minute and the check after it fails at two.
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT));
        final Conversation conversation = new Conversation(model,
                List.of(new DataSplitterStep(FIXTURE.compiler()), new StandInXsltStep()),
                Scorecard.of(List.of(CheckSetting.of(Check.COMPILE, CheckState.GATE)),
                        List.of(new CompileScorer())), ticking(60_000));

        final Outcome outcome = conversation.run(policy().copy().attemptBudgetMs(90_000).build(), SAMPLE);

        assertThat(outcome).isInstanceOf(Abandoned.class);
        assertThat(((Abandoned) outcome).reason())
                .isEqualTo("Ran out of time at \"Choose the elements\" (question 1).");
        assertThat(((Abandoned) outcome).report().getDetails())
                .containsExactly("Each run may take 1 minute 30 seconds; this one had taken 2 minutes.");
        assertThat(model.questions()).describedAs("the first question was asked; the second was not").hasSize(1);
        assertThat(outcome.transcript()).hasSize(1);
    }

    @Test
    void timeSpentWaitingOutTheProvidersRefusalsIsNotCountedAgainstTheBudget() {
        // The same conversation, clock and budget as above, which ran out of time after its first question.
        // This time the advisor says it spent ten minutes of each question waiting out a rate limit, which
        // more than covers the minutes the clock moves on, so the run is not stopped for time and learns.
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT)) {
            private long waitedMs;

            @Override
            public String ask(final List<Exchange> transcript, final Question question) {
                waitedMs += 600_000;
                return super.ask(transcript, question);
            }

            @Override
            public long millisWaited() {
                return waitedMs;
            }
        };
        final Conversation conversation = new Conversation(model,
                List.of(new DataSplitterStep(FIXTURE.compiler()), new StandInXsltStep()),
                Scorecard.of(List.of(CheckSetting.of(Check.COMPILE, CheckState.GATE)),
                        List.of(new CompileScorer())), ticking(60_000));

        final Outcome outcome = conversation.run(policy().copy().attemptBudgetMs(90_000).build(), SAMPLE);

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions()).hasSize(3);
    }

    @Test
    void anAttemptThatOutrunsItsTokenBudgetIsAbandoned() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT)) {
            private long tokens;

            @Override
            public String ask(final List<Exchange> transcript, final Question question) {
                tokens += 700;
                return super.ask(transcript, question);
            }

            @Override
            public long tokensUsed() {
                return tokens;
            }
        };

        final Outcome outcome = conversation(model).run(policy().copy().tokenBudget(1000L).build(), SAMPLE);

        assertThat(outcome).isInstanceOf(Abandoned.class);
        assertThat(((Abandoned) outcome).reason()).startsWith("Ran out of tokens at ");
        assertThat(((Abandoned) outcome).report().getDetails())
                .containsExactly("A run may spend 1,000 tokens; this one had spent 1,400.");
        assertThat(model.questions()).hasSize(2);
    }

    @Test
    void asksTheChainThenEachConfigurationInChainOrderAndTranslatesTheSample() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT));

        final Outcome outcome = conversation(model).run(policy(), SAMPLE);

        assertThat(model.questions()).hasSize(3);
        final Chain chain = (Chain) model.questions().get(0);
        assertThat(chain.allowedElements())
                .describedAs("the document allows four; only the two with runners are offered")
                .containsExactly("DSParser", "XSLTFilter");
        assertThat(chain.sample().text()).isEqualTo(CSV.input());
        assertThat(chain.sample().headers())
                .describedAs("only the feed and type reach the model")
                .containsExactly(
                        Map.entry(MetaFields.FIELD_FEED, "DOOR-ACCESS"),
                        Map.entry(MetaFields.FIELD_TYPE, "Raw Events"));

        final Configuration parser = (Configuration) model.questions().get(1);
        assertThat(parser.elementType()).isEqualTo("DSParser");
        assertThat(parser.documentType()).isEqualTo("TextConverter");
        assertThat(parser.input())
                .describedAs("the first element is given the sample itself")
                .isEqualTo(CSV.input());
        assertThat(model.transcriptAt(1)).hasSize(1);

        final Configuration transform = (Configuration) model.questions().get(2);
        assertThat(transform.elementType()).isEqualTo("XSLTFilter");
        assertThat(transform.documentType()).isEqualTo("XSLT");
        assertThat(transform.input())
                .describedAs("the transform question carries the parser's real output, not a description")
                .isEqualTo(CSV.expectedRecords());
        assertThat(model.transcriptAt(2)).hasSize(2);

        assertThat(outcome).isInstanceOf(Learned.class);
        final Learned learned = (Learned) outcome;
        assertThat(learned.chain()).extracting(LearnedStep::elementType).containsExactly("DSParser", "XSLTFilter");
        assertThat(learned.chain().get(0).configuration()).isEqualTo(CSV.configuration());
        assertThat(learned.chain().get(1).configuration()).isEqualTo(XSLT);
        assertThat(learned.output()).isEqualTo(EXPECTED_EVENTS);
        assertThat(learned.transcript()).hasSize(3);
    }

    @Test
    void aLaterRoundStartedFromWhatWasSettledIsAskedOnlyForTheTransform() {
        final Learned first = (Learned) conversation(new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT))).run(policy(), SAMPLE);
        final List<StoredError> opening = List.of(new StoredError(Severity.ERROR, null, new ElementId("Stage"),
                "Learning, round 2: records the sample did not hold"));
        final CannedAdvisor model = new CannedAdvisor(CannedAdvisor.fenced(XSLT));

        final Outcome outcome = conversation(model).startingFrom(first.settled()).run(policy(), SAMPLE, opening);

        // The chain and the parser are kept: the first question is the transform's, shown the parser's real
        // output, the stylesheet it is to improve on and the round's evidence, with no earlier turns
        assertThat(model.questions()).singleElement().isInstanceOfSatisfying(Configuration.class, transform -> {
            assertThat(transform.elementType()).isEqualTo("XSLTFilter");
            assertThat(transform.input()).isEqualTo(CSV.expectedRecords());
            assertThat(transform.previousConfiguration()).isEqualTo(XSLT);
            assertThat(transform.feedback()).isEqualTo(opening);
        });
        assertThat(model.transcriptAt(0)).isEmpty();
        final Learned learned = (Learned) outcome;
        assertThat(learned.chain()).extracting(LearnedStep::configuration)
                .containsExactly(CSV.configuration(), XSLT);
        assertThat(learned.output()).isEqualTo(EXPECTED_EVENTS);
        assertThat(learned.transcript()).hasSize(1);
        assertThat(learned.settled().transformAt()).isEqualTo(first.settled().transformAt());
    }

    @Test
    void aLaterRoundReopeningTheParserAsksItAgainShownWhatItHad() {
        final Learned first = (Learned) conversation(new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT))).run(policy(), SAMPLE);
        final CannedAdvisor model = new CannedAdvisor(
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT));

        final Outcome outcome = conversation(model).startingFrom(first.settled().reopeningTheParser())
                .run(policy(), SAMPLE);

        assertThat(outcome).isInstanceOf(Learned.class);
        assertThat(model.questions()).extracting(question -> ((Configuration) question).elementType())
                .containsExactly("DSParser", "XSLTFilter");
        assertThat(((Configuration) model.questions().getFirst()).previousConfiguration())
                .isEqualTo(CSV.configuration());
    }

    @Test
    void aLaterRoundStartedAtTheTransformFollowsTheFlowsRuleBackToTheParser() {
        // The transform's rule sends a refused stylesheet back to the parser, as target-first's does when the
        // parser's records lack what the transform needs. A round started at the transform still follows it
        final LearningFlowDoc doc = policy().copy().flow(FlowExamples.flow(FlowExample.DIRECT).withSteps(List.of(
                FlowStep.builder(QuestionKind.CHAIN).build(),
                FlowStep.builder(QuestionKind.CONFIGURE).role(ConfigureRole.PARSER).build(),
                FlowStep.builder(QuestionKind.CONFIGURE)
                        .role(ConfigureRole.TRANSFORM)
                        .goTo(StepOutcome.COMPILE_FAILED, "parser")
                        .build()))).build();
        final Learned first = (Learned) conversation(new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT))).run(doc, SAMPLE);
        final CannedAdvisor model = new CannedAdvisor(
                CannedAdvisor.fenced("<not a stylesheet"),
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT));

        final Outcome outcome = conversation(model).startingFrom(first.settled()).run(doc, SAMPLE);

        assertThat(outcome).isInstanceOf(Learned.class);
        assertThat(model.questions()).extracting(question -> ((Configuration) question).elementType())
                .containsExactly("XSLTFilter", "DSParser", "XSLTFilter");
        assertThat(((Configuration) model.questions().get(1)).previousConfiguration())
                .describedAs("the parser is shown what it had")
                .isEqualTo(CSV.configuration());
    }

    @Test
    void feedbackGoesToTheStepThatFailedAndTheChainIsNotReAsked() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser, XSLTFilter",
                CannedAdvisor.fenced(BAD_CSV.configuration()),
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT));

        final Outcome outcome = conversation(model).run(policy(), SAMPLE);

        assertThat(outcome).isInstanceOf(Learned.class);
        assertThat(model.questions()).hasSize(4);
        final Configuration first = (Configuration) model.questions().get(1);
        final Configuration reAsk = (Configuration) model.questions().get(2);
        assertThat(first.feedback()).isEmpty();
        assertThat(reAsk.elementType()).isEqualTo("DSParser");
        assertThat(reAsk.previousConfiguration()).isEqualTo(BAD_CSV.configuration());
        assertThat(reAsk.feedback())
                .describedAs("the compile gate's diagnostics are the feedback")
                .isNotEmpty()
                .allMatch(error -> error.getSeverity().greaterThanOrEqual(Severity.ERROR));
        assertThat(model.questions().get(3)).isInstanceOf(Configuration.class);
    }

    @Test
    void aReplyThatIsNotADocumentIsRefusedWithFeedback() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser, XSLTFilter",
                "I would suggest splitting on commas.",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT));

        final Outcome outcome = conversation(model).run(policy(), SAMPLE);

        assertThat(outcome).isInstanceOf(Learned.class);
        final Configuration reAsk = (Configuration) model.questions().get(2);
        assertThat(reAsk.previousConfiguration()).isNull();
        assertThat(reAsk.feedback()).extracting(StoredError::getMessage)
                .singleElement()
                .asString()
                .contains("not a single TextConverter document");
    }

    @Test
    void aChainOutsideTheAllowedSetIsRefusedWithFeedback() {
        final CannedAdvisor model = new CannedAdvisor(
                "CombinedParser",
                "DSParser",
                CannedAdvisor.fenced(CSV.configuration()));

        final Outcome outcome = conversation(model).run(policy(), SAMPLE);

        assertThat(outcome).isInstanceOf(Learned.class);
        final Chain reAsk = (Chain) model.questions().get(1);
        assertThat(reAsk.feedback()).extracting(StoredError::getMessage)
                .singleElement()
                .asString()
                .contains("allowed element types");
        assertThat(((Learned) outcome).output()).isEqualTo(CSV.expectedRecords());
    }

    @Test
    void theChainQuestionIsSkippedWhenOneElementIsAllowed() {
        // The stream is XML with no split step in the flow, so what one record is is asked in its place
        final CannedAdvisor model = new CannedAdvisor("record", CannedAdvisor.fenced(XSLT));
        final LearningFlowDoc transformOnly = policy().copy().allowedElements(List.of("XSLTFilter")).build();

        final Outcome outcome = conversation(model).run(transformOnly, Sample.of(CSV.expectedRecords()));

        assertThat(model.questions()).hasSize(2);
        assertThat(model.questions().get(0)).isInstanceOf(Question.Split.class);
        assertThat(model.questions().get(1)).isInstanceOf(Configuration.class);
        assertThat(((Learned) outcome).output()).isEqualTo(EXPECTED_EVENTS);
    }

    @Test
    void abandonsAStepAfterMaxAttempts() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser",
                CannedAdvisor.fenced(BAD_CSV.configuration()),
                CannedAdvisor.fenced(BAD_CSV.configuration()));
        final LearningFlowDoc twoAttempts = policy().copy().maxAttempts(2).build();

        final Outcome outcome = conversation(model).run(twoAttempts, SAMPLE);

        assertThat(outcome).isInstanceOf(Abandoned.class);
        final Abandoned abandoned = (Abandoned) outcome;
        assertThat(abandoned.reason()).isEqualTo("Couldn't write the parser: all 2 answers fell short.");
        assertThat(abandoned.report().getDetails()).first().isEqualTo("It was writing DSParser.");
        assertThat(abandoned.diagnostics())
                .describedAs("the last try's diagnostics never reached a question, so they travel here")
                .isNotEmpty();
        assertThat(abandoned.transcript()).hasSize(3);
    }

    @Test
    void aPolicyAllowingNothingRunnableIsAbandonedBeforeAsking() {
        final CannedAdvisor model = new CannedAdvisor();
        final LearningFlowDoc jsonOnly = policy().copy().allowedElements(List.of("JSONParser")).build();

        final Outcome outcome = conversation(model).run(jsonOnly, SAMPLE);

        assertThat(outcome).isInstanceOf(Abandoned.class);
        assertThat(((Abandoned) outcome).report().getDetails()).containsExactly("It allows: JSONParser.");
        assertThat(model.questions()).isEmpty();
    }

    @Test
    void aRunOnlyElementThatFailsSendsTheRunBackToTheChainOnce() {
        final StepRunner passThrough = new StepRunner() {
            @Override
            public String elementType() {
                return "XMLParser";
            }

            @Override
            public String elementId() {
                return "xmlParser";
            }

            @Override
            public Optional<Configured> configured() {
                return Optional.empty();
            }

            @Override
            public StepResult run(final String configuration, final String input) {
                return new StepResult(null, List.of(new StoredError(
                        Severity.FATAL_ERROR, null, new ElementId(elementId()), "not XML")));
            }
        };
        // The first chain fails when run, so the chain question is asked again, once, told why; the same chain
        // would be refused, so the model chooses another, which fails too
        final CannedAdvisor model = new CannedAdvisor("XMLParser, XSLTFilter", "XMLParser");
        final Conversation conversation = new Conversation(model, List.of(passThrough, new StandInXsltStep()),
                Scorecard.of(List.of(), List.of()), Clock.systemUTC());

        // XMLParser takes no configuration and is only run. The document allows it so that the conversation
        // offers it, with the failing stand-in above as its runner
        final LearningFlowDoc doc = policy().copy().allowedElements(List.of("XMLParser", "XSLTFilter")).build();
        final Outcome outcome = conversation.run(doc, SAMPLE);

        assertThat(outcome).isInstanceOf(Abandoned.class);
        final Abandoned abandoned = (Abandoned) outcome;
        assertThat(abandoned.reason()).isEqualTo("Couldn't run the chain XMLParser: XMLParser failed on its input.");
        assertThat(abandoned.report().getStep()).isEqualTo("chain");
        assertThat(abandoned.diagnostics()).extracting(StoredError::getMessage).containsExactly("not XML");
        assertThat(model.questions()).hasSize(2).allMatch(question -> question instanceof Question.Chain);
        assertThat(model.questions().get(1).feedback()).extracting(StoredError::getMessage)
                .anyMatch(message -> message.contains("The chain XMLParser -> XSLTFilter cannot run on this stream"));
    }

    @Test
    void aRunOnlyElementThatFailsIsARunFailureAndOnlyItsOwnRuleIsFollowed() {
        // No configuration was asked for, so nothing failed to compile and the outcome is run-failed. The one
        // run is the step's only candidate, so the step is then spent and its 'when spent' rule applies too.
        final StepRunner failing = new StepRunner() {
            @Override
            public String elementType() {
                return "XMLParser";
            }

            @Override
            public String elementId() {
                return "xmlParser";
            }

            @Override
            public Optional<Configured> configured() {
                return Optional.empty();
            }

            @Override
            public boolean parser() {
                return true;
            }

            @Override
            public StepResult run(final String configuration, final String input) {
                return new StepResult(null, List.of(new StoredError(
                        Severity.FATAL_ERROR, null, new ElementId(elementId()), "not XML")));
            }
        };
        // The step's own rule for a run failure takes the flow to 'end'. A rule for when the step's candidates
        // are spent does not: running the same element on the same input again cannot help, so the chain
        // question is asked again instead, and the second chain fails too.
        for (final Transition transition : List.of(new Transition(StepOutcome.RUN_FAILED, Transition.END),
                new Transition(null, Transition.END))) {
            final boolean ruled = transition.getOn() == StepOutcome.RUN_FAILED;
            final CannedAdvisor model = new CannedAdvisor("XMLParser, XSLTFilter", "XMLParser");
            final LearningFlowDoc doc = policy().copy().flow(FlowExamples.flow(FlowExample.DIRECT).withSteps(List.of(
                    FlowStep.builder(QuestionKind.CHAIN).elements("XMLParser", "XSLTFilter").build(),
                    new FlowStep(null, QuestionKind.CONFIGURE, ConfigureRole.PARSER, null, null, null,
                            List.of(transition)),
                    FlowStep.builder(QuestionKind.CONFIGURE).role(ConfigureRole.TRANSFORM).build()))).build();
            final Conversation conversation = new Conversation(model, List.of(failing, new StandInXsltStep()),
                    Scorecard.of(List.of(), List.of()), Clock.systemUTC());

            final Outcome outcome = conversation.run(doc, SAMPLE);

            assertThat(outcome).describedAs(transition.toString()).isInstanceOf(Abandoned.class);
            if (ruled) {
                // The transition was followed: the flow went to 'end', where the missing configurations are
                // reported, rather than abandoning at the parser.
                assertThat(((Abandoned) outcome).reason()).describedAs(transition.toString())
                        .startsWith("The learning steps ended without writing ");
                assertThat(model.questions()).hasSize(1);
            } else {
                assertThat(((Abandoned) outcome).reason()).describedAs(transition.toString())
                        .isEqualTo("Couldn't run the chain XMLParser: XMLParser failed on its input.");
                assertThat(model.questions()).hasSize(2);
            }
        }
        final CannedAdvisor model = new CannedAdvisor("XMLParser, XSLTFilter", "XMLParser");
        final LearningFlowDoc doc = policy().copy().flow(FlowExamples.flow(FlowExample.DIRECT).withSteps(List.of(
                FlowStep.builder(QuestionKind.CHAIN).elements("XMLParser", "XSLTFilter").build(),
                FlowStep.builder(QuestionKind.CONFIGURE)
                        .role(ConfigureRole.PARSER)
                        .goTo(StepOutcome.COMPILE_FAILED, "end")
                        .build(),
                FlowStep.builder(QuestionKind.CONFIGURE).role(ConfigureRole.TRANSFORM).build()))).build();
        final Outcome outcome = new Conversation(model, List.of(failing, new StandInXsltStep()),
                Scorecard.of(List.of(), List.of()), Clock.systemUTC()).run(doc, SAMPLE);
        assertThat(((Abandoned) outcome).reason()).describedAs("nothing was compiled, so compile-failed is not it")
                .isEqualTo("Couldn't run the chain XMLParser: XMLParser failed on its input.");
    }

    @Test
    void feedbackCarriedToARunOnlyElementReachesTheNextQuestionAsked() {
        // A transition goes to a CONFIGURE step whose element takes no configuration. Nothing is asked there,
        // so the feedback the transition carried is kept for the transform, which is asked next.
        final StepRunner passThrough = new StepRunner() {
            @Override
            public String elementType() {
                return "XMLParser";
            }

            @Override
            public String elementId() {
                return "xmlParser";
            }

            @Override
            public Optional<Configured> configured() {
                return Optional.empty();
            }

            @Override
            public boolean parser() {
                return true;
            }

            @Override
            public StepResult run(final String configuration, final String input) {
                return new StepResult("<records xmlns=\"records:2\"><record/></records>", List.of());
            }
        };
        // XMLParser writes XML, so what one record is is asked after the chain
        final CannedAdvisor model = new CannedAdvisor("XMLParser, XSLTFilter", "record", "not a stylesheet",
                Scenarios.fenced(XSLT));
        final LearningFlowDoc doc = policy().copy().flow(FlowExamples.flow(FlowExample.DIRECT).withSteps(List.of(
                FlowStep.builder(QuestionKind.CHAIN).elements("XMLParser", "XSLTFilter").build(),
                FlowStep.builder(QuestionKind.CONFIGURE).role(ConfigureRole.PARSER).build(),
                FlowStep.builder(QuestionKind.CONFIGURE)
                        .role(ConfigureRole.TRANSFORM)
                        .goTo(StepOutcome.REFUSED, "parser")
                        .build()))).build();
        final Conversation conversation = new Conversation(model, List.of(passThrough, new StandInXsltStep()),
                Scorecard.of(List.of(), List.of()), Clock.systemUTC());

        final Outcome outcome = conversation.run(doc, SAMPLE);

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions()).hasSize(4);
        assertThat(model.questions().get(3).feedback()).extracting(StoredError::getMessage)
                .anyMatch(message -> message.contains("was not a single XSLT document"));
    }

    @Test
    void jsonReadWithNoSplitStepIsAskedWhatOneRecordIsSoYieldCountsEachRecord() {
        // Runs LF12-11-A, B and C: a flow with no split step settled no boundary for JSON, so yield counted the
        // document's root as the one record, scored 0.1 against ten events, and refused every correct answer
        final CannedAdvisor model = new CannedAdvisor("JSONParser -> XSLTFilter", "root",
                CannedAdvisor.fenced(JSON_XSLT));
        final LearningFlowDoc doc = policy().copy().allowedElements(List.of("DSParser", "JSONParser", "XSLTFilter"))
                .build();

        final Outcome outcome = jsonYieldGated(model).run(doc, Sample.of(JSON_LINES));

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions()).hasSize(3);
        assertThat(model.questions().get(1)).isInstanceOf(Question.Split.class);
        assertThat(((Learned) outcome).boundary()).isNotNull();
    }

    @Test
    void aFlowWithItsOwnSplitStepIsNotAskedWhatOneRecordIsTwice() {
        final CannedAdvisor model = new CannedAdvisor("JSONParser -> XSLTFilter", "root",
                CannedAdvisor.fenced(JSON_XSLT));
        final LearningFlowDoc doc = policy().copy().allowedElements(List.of("DSParser", "JSONParser", "XSLTFilter"))
                .flow(new LearningFlow(List.of(
                        FlowStep.of(QuestionKind.CHAIN),
                        FlowStep.of(QuestionKind.SPLIT),
                        FlowStep.builder(QuestionKind.CONFIGURE).role(ConfigureRole.PARSER).build(),
                        FlowStep.builder(QuestionKind.CONFIGURE).role(ConfigureRole.TRANSFORM).build()), null, null))
                .build();

        final Outcome outcome = jsonYieldGated(model).run(doc, Sample.of(JSON_LINES));

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions()).hasSize(3)
                .filteredOn(question -> question instanceof Question.Split).hasSize(1);
    }

    @Test
    void aChainThatPutsAParserAfterAnotherIsRefused() {
        // Runs LF12-11-A, B and C chose DSParser -> JSONParser -> XSLTFilter for JSON lines six times; JSONParser
        // was then given the Data Splitter's XML, and every session parked
        final CannedAdvisor model = new CannedAdvisor("DSParser -> JSONParser -> XSLTFilter",
                "JSONParser -> XSLTFilter", "root", CannedAdvisor.fenced(JSON_XSLT));
        final LearningFlowDoc doc = policy().copy().allowedElements(List.of("DSParser", "JSONParser", "XSLTFilter"))
                .build();

        final Outcome outcome = jsonYieldGated(model).run(doc, Sample.of(JSON_LINES));

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions().get(1)).isInstanceOf(Chain.class);
        assertThat(model.questions().get(1).feedback()).extracting(StoredError::getMessage)
                .anyMatch(message -> message.contains("A chain has at most one parser, and it comes first"));
    }

    @Test
    void aChainThatCannotRunIsNotChosenAgain() {
        // The model chooses the chain that failed once more: it is refused without being run, and its next
        // choice, which can run, is learned
        final CannedAdvisor model = new CannedAdvisor("JSONParser -> XSLTFilter", "JSONParser -> XSLTFilter",
                "DSParser -> XSLTFilter", CannedAdvisor.fenced(CSV.configuration()), CannedAdvisor.fenced(XSLT));
        final LearningFlowDoc doc = policy().copy().allowedElements(List.of("DSParser", "JSONParser", "XSLTFilter"))
                .build();

        final Outcome outcome = new Conversation(model, List.of(new DataSplitterStep(FIXTURE.compiler()),
                new JsonStep(), new StandInXsltStep()), Scorecard.of(List.of(CheckSetting.of(Check.COMPILE,
                CheckState.GATE)), List.of(new CompileScorer())), Clock.systemUTC()).run(doc, SAMPLE);

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions()).hasSize(5);
        assertThat(model.questions().get(1).feedback()).extracting(StoredError::getMessage)
                .anyMatch(message -> message.contains("The chain JSONParser -> XSLTFilter cannot run on this "
                                                      + "stream: JSONParser failed on its input"));
        assertThat(model.questions().get(2).feedback()).extracting(StoredError::getMessage)
                .anyMatch(message -> message.contains("has already been tried and cannot run on this stream"));
    }

    @Test
    void aHeldRecordDeclaredSkippedIsNotFailedByTheYieldGate() {
        // Yield measures a whole stream: events out per record in. A held record is judged alone, so one
        // that is rightly declared skipped is 0 events from 1 record, and a yield gate judged on it would
        // refuse a correct stylesheet. The sample makes one event per record, so yield passes there.
        final String skipsHeartbeats = XSLT.replace("<xsl:template match=\"record\">",
                "<xsl:template match=\"record[data[@name='what']/@value = 'heartbeat']\">\n"
                + "    <Skipped xmlns=\"learningflow:skips\" reason=\"A heartbeat is not an event\"/>\n"
                + "  </xsl:template>\n\n"
                + "  <xsl:template match=\"record\">");
        final String heartbeat = "<records xmlns=\"records:2\"><record><data name=\"what\" value=\"heartbeat\"/>"
                                 + "</record></records>";
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(skipsHeartbeats));
        final Conversation conversation = new Conversation(model,
                List.of(new DataSplitterStep(FIXTURE.compiler()), new StandInXsltStep()),
                Scorecard.of(List.of(CheckSetting.of(Check.COMPILE, CheckState.GATE),
                                new CheckSetting(Check.YIELD, CheckState.GATE, 0.9, null)),
                        List.of(new CompileScorer(), new YieldScorer())), Clock.systemUTC())
                .heldTo(List.of(heartbeat));

        final Outcome outcome = conversation.run(policy(), SAMPLE);

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions()).describedAs("the chain, the parser and one transform").hasSize(3);
    }

    @Test
    void aStepWhoseCandidatesFallShortAlikeThreeTimesStopsAskingAndGoesOnSpent() {
        // Each transform writes no event, so each scores 0 on the yield gate: after three alike the step goes to
        // the exhaustion step rather than asking for its other two candidates
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(NO_EVENTS),
                CannedAdvisor.fenced(NO_EVENTS),
                CannedAdvisor.fenced(NO_EVENTS),
                CannedAdvisor.fenced(NO_EVENTS));

        final Outcome outcome = yieldGated(model).run(exhaustible(5), SAMPLE);

        assertThat(outcome).isInstanceOf(Abandoned.class);
        assertThat(model.questions())
                .extracting(Question::kindOf)
                .containsExactly(QuestionKind.CHAIN, QuestionKind.CONFIGURE, QuestionKind.CONFIGURE,
                        QuestionKind.CONFIGURE, QuestionKind.CONFIGURE, QuestionKind.ADMIT);
        assertThat(Conversation.MOST_ALIKE).isEqualTo(3);
    }

    @Test
    void aStepWhoseLastCandidateFallsShortAlikeAsksNoFewerThanItsLimit() {
        // Three alike on the step's last candidate: the step was spent anyway
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(NO_EVENTS),
                CannedAdvisor.fenced(NO_EVENTS),
                CannedAdvisor.fenced(NO_EVENTS),
                CannedAdvisor.fenced(NO_EVENTS));

        yieldGated(model).run(exhaustible(3), SAMPLE);

        assertThat(model.questions()).extracting(Question::kindOf)
                .containsExactly(QuestionKind.CHAIN, QuestionKind.CONFIGURE, QuestionKind.CONFIGURE,
                        QuestionKind.CONFIGURE, QuestionKind.CONFIGURE, QuestionKind.ADMIT);
    }

    @Test
    void candidatesAtTheSameScoreWithDifferentFaultsAreNotAlike() {
        // Each candidate scores 0.5, told a different fault each time: the model is still moving, so the step
        // asks all five before going to the exhaustion step
        final CannedAdvisor model = numberedTransforms();

        standInGated(model, Check.YIELD, 0.5, true).run(exhaustible(5), SAMPLE);

        assertThat(model.questions()).extracting(Question::kindOf)
                .containsExactly(QuestionKind.CHAIN, QuestionKind.CONFIGURE, QuestionKind.CONFIGURE,
                        QuestionKind.CONFIGURE, QuestionKind.CONFIGURE, QuestionKind.CONFIGURE,
                        QuestionKind.CONFIGURE, QuestionKind.ADMIT);
    }

    @Test
    void candidatesAtTheSameScoreToldTheSameFaultAreAlike() {
        final CannedAdvisor model = numberedTransforms();

        standInGated(model, Check.YIELD, 0.5, false).run(exhaustible(5), SAMPLE);

        assertThat(model.questions()).extracting(Question::kindOf)
                .containsExactly(QuestionKind.CHAIN, QuestionKind.CONFIGURE, QuestionKind.CONFIGURE,
                        QuestionKind.CONFIGURE, QuestionKind.CONFIGURE, QuestionKind.ADMIT);
    }

    @Test
    void conformanceScoresOfZeroAreNeverAlike() {
        // Run LF12-11-C's NESTED_AUDIT Strict: three zeros, with 8, 7 and 11 schema errors, stopped the step,
        // where in run LF12-10-B the fifth answer passed. Even told the same words, a zero only says no event
        // is valid yet
        final CannedAdvisor model = numberedTransforms();

        standInGated(model, Check.CONFORMANCE, 0.0, false).run(exhaustible(5), SAMPLE);

        // The parser and all five transforms
        assertThat(model.questions()).extracting(Question::kindOf).filteredOn(kind -> kind == QuestionKind.CONFIGURE)
                .hasSize(6);
    }

    @Test
    void conformanceScoresAboveZeroToldTheSameFaultAreAlike() {
        final CannedAdvisor model = numberedTransforms();

        standInGated(model, Check.CONFORMANCE, 0.26, false).run(exhaustible(5), SAMPLE);

        // The parser and three transforms
        assertThat(model.questions()).extracting(Question::kindOf).filteredOn(kind -> kind == QuestionKind.CONFIGURE)
                .hasSize(4);
    }

    @Test
    void aRevisionWhoseCandidatesAreSpentStopsRatherThanWritingMarkedUnknowns() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(NO_EVENTS));

        final Outcome outcome = yieldGated(model).noExhaustion(true).run(exhaustible(1), SAMPLE);

        assertThat(outcome).isInstanceOf(Abandoned.class);
        final Abandoned abandoned = (Abandoned) outcome;
        assertThat(abandoned.exit()).isEqualTo(FlowExit.PARK);
        assertThat(abandoned.report().getDetails())
                .anyMatch(detail -> detail.contains("a revision does not go to the exhaustion step"));
        assertThat(model.questions()).extracting(Question::kindOf)
                .describedAs("no admission question")
                .containsExactly(QuestionKind.CHAIN, QuestionKind.CONFIGURE, QuestionKind.CONFIGURE);
    }

    @Test
    void aRoundContinuingAnExhaustionCandidateStartsAtTheExhaustionStepEvenWhenRevising() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(NO_EVENTS));

        yieldGated(model).admitFirst(true).noExhaustion(true).run(exhaustible(5), SAMPLE);

        assertThat(model.questions()).extracting(Question::kindOf)
                .describedAs("the transform is not asked; the admission is")
                .containsExactly(QuestionKind.CHAIN, QuestionKind.CONFIGURE, QuestionKind.ADMIT);
    }

    @Test
    void aCandidateThatWritesWhatAPersonMarkedAsWrongIsAskedAgain() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(XSLT),
                CannedAdvisor.fenced(FAILED_IS_A_LOGON));
        final Conversation conversation = conversation(model).flaggedBy(List.of(markedFailedLogon()));

        final Outcome outcome = conversation.run(policy(), SAMPLE);

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions())
                .describedAs("the chain, the parser, the transform that wrote what was marked, and the one "
                             + "that didn't")
                .hasSize(4);
        assertThat(model.questions().get(3).feedback()).extracting(StoredError::getMessage)
                .anyMatch(message -> message.contains("On record 7 (1 of 1 a person marked as translated wrongly)")
                                     && message.contains("writes exactly what the person marked as wrong")
                                     && message.contains("<Action>Logoff</Action>"));
    }

    @Test
    void aCandidateThatTranslatesAMarkedRecordDifferentlyPassesAtOnce() {
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(FAILED_IS_A_LOGON));
        final Conversation conversation = conversation(model).flaggedBy(List.of(markedFailedLogon()));

        final Outcome outcome = conversation.run(policy(), SAMPLE);

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions())
                .describedAs("the parser is not held to the marked records: only the transform writes events")
                .hasSize(3);
    }

    @Test
    void aCandidateThatFailsOnAMarkedRecordIsAskedAgain() {
        final String failsOnIt = XSLT.replace("<xsl:template match=\"record\">",
                "<xsl:template match=\"record[data[@name='what']/@value = 'failed']\">\n"
                + "    <xsl:message terminate=\"yes\">cannot translate a failed logon</xsl:message>\n"
                + "  </xsl:template>\n\n"
                + "  <xsl:template match=\"record\">");
        final CannedAdvisor model = new CannedAdvisor(
                "DSParser -> XSLTFilter",
                CannedAdvisor.fenced(CSV.configuration()),
                CannedAdvisor.fenced(failsOnIt),
                CannedAdvisor.fenced(FAILED_IS_A_LOGON));
        final Conversation conversation = conversation(model).flaggedBy(List.of(markedFailedLogon()));

        final Outcome outcome = conversation.run(policy(), SAMPLE);

        assertThat(outcome).describedAs(outcome.toString()).isInstanceOf(Learned.class);
        assertThat(model.questions())
                .describedAs("the sample has no failed logon, so only the marked record shows the fault")
                .hasSize(4);
    }

    // The failed logon a person marked, as the Data Splitter cuts it, with what csv-logon.xsl wrote for it
    private static FlaggedRecord markedFailedLogon() {
        final String output = new StandInXsltStep().run(XSLT, FAILED_LOGON).output();
        assertThat(output).contains("<Action>Logoff</Action>");
        return new FlaggedRecord(7, FAILED_LOGON, output);
    }

    private static Golden golden(final String stem) {
        return ExtractionCorpus.goldens().stream()
                .filter(golden -> golden.stem().equals(stem))
                .findFirst()
                .orElseThrow();
    }

    private static Failing failing(final String stem) {
        return ExtractionCorpus.failing().stream()
                .filter(failing -> failing.stem().equals(stem))
                .findFirst()
                .orElseThrow();
    }

}
