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

import stroom.learningflow.extraction.DataSplitterStep;
import stroom.learningflow.extraction.JsonStep;
import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.extraction.RecordJoin;
import stroom.learningflow.extraction.RecordSplit;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.StepRunner;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.learning.Templates;
import stroom.learningflow.scenario.Scenarios;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.scoring.ConfinedXml;
import stroom.learningflow.scoring.MarkerScorer;
import stroom.learningflow.scoring.Rerun;
import stroom.learningflow.scoring.SchemaConformanceScorer;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.shared.Template;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.learningflow.transformation.LearnedStylesheetCheck;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.StoredError;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// What phase 0.6 of the mapping language's plan needs to compare the two ways a model may write a
/// translation: the feeds, the question each arm is asked, and how a reply is judged.
///
/// Both arms are given the same feed, the same records, the same account of event-logging and the same
/// rules, and a worked example of the same made-up VPN feed, which is in none of the tests. They differ only
/// in what they are asked to write: an XSLT stylesheet, or a mapping that Stroom compiles. A reply is judged
/// the same way in both arms once it is a stylesheet: the static check, a run over every record, and schema
/// validation.
final class ComparisonHarness {

    static final NodeFixture NODE = new NodeFixture();
    static final TargetSchema TARGET = NODE.targetSchemas().resolve(NODE.eventLoggingSchemaRef()).orElseThrow();
    static final TargetProfile PROFILE = TargetProfile.of(TARGET).orElseThrow();
    static final StreamFacts FACTS = new StreamFacts(1L, "FEED", "Raw Events",
            Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of());
    /// The most records of a feed shown to the model, as a node shows a few rather than the whole sample.
    private static final int SHOWN = 6;
    private static final int MOST_FEEDBACK = 12;
    /// Where the demo feeds' records and reference events are kept.
    private static final String CORPUS = "/stroom/learningflow/mapping/corpus/";
    private static final Pattern FENCED = Pattern.compile("```[\\w-]*[ \\t]*\\R(.*?)\\R[ \\t]*```", Pattern.DOTALL);

    /// The made-up record both worked examples translate.
    static final String EXAMPLE_RECORD = """
            <records xmlns="records:2"><record><data name="when" value="2026-03-01 08:00:01"/>\
            <data name="who" value="jsmith"/><data name="gateway" value="vpn02"/>\
            <data name="event" value="CONNECT"/><data name="status" value="OK"/></record></records>""";

    private static final String RULES = """
            Rules: write every datetime as an ISO 8601 instant in UTC with milliseconds, e.g. \
            2026-11-11T09:18:19.000Z; where the input leaves out the year or the zone, parse it with \
            stroom:format-date(value, pattern) rather than guessing. Every record must become an Event, or, \
            where it is deliberately not an event, a <Skipped xmlns="learningflow:skips" reason="..."/> marker \
            saying why.""";

    /// The sentence about values the sample did not hold, which the production question does not have.
    static final String UNSEEN_RULE = """
            Where a record holds a value you have not seen in these records, skip it the same way: do not give \
            a value you have not seen the meaning of one you have, because the translation will meet values \
            these records do not hold.""";

    private static final String XSLT_LANGUAGE = """
            Write an XSLT 2.0 stylesheet. Declare xmlns:stroom="stroom" for stroom:format-date and \
            stroom:meta. Do not use document(), unparsed-text() or other functions that read outside the \
            record.""";

    private static final String MAPPING_LANGUAGE = """
            Write a mapping, which Stroom compiles into a stylesheet. A mapping is one JSON object with:
            - "input": "records:2" for Data Splitter records, "json" for JSON (as Stroom's JSON parser writes \
            it, in the http://www.w3.org/2013/XSL/json namespace), or "xml " followed by the records' own \
            namespace (just "xml" for none).
            - "record": the element that is one record, e.g. "record".
            - "values": named XPath expressions over one record. A value called x is used elsewhere as $x, \
            and may use only the values written before it.
            - "tables": named tables. Each has "from" (the value it reads, e.g. "$action"), optionally \
            "match": "contains" (the default is equals), "rows" (each code the records hold and what it \
            means). A table called t is used as $t. Give every code these records hold a row. A value no row \
            matches is not yours to decide: Stroom holds the stream and relearns with that record, so there is \
            no "otherwise" to write.
            - "output": event-logging paths below Event, e.g. "EventDetail/Authenticate/Action", each holding \
            an XPath expression (a constant is a quoted string, e.g. "'Logon'"), or {"remaining": "data"} for \
            the record's fields its event does not write. A step written {$t} is an element named by table t, e.g. \
            "EventDetail/{$detail}/Document/Name". Stroom writes the event's elements in schema order and \
            leaves out any whose value is empty.
            - "kinds" (only where records become different shapes of event, e.g. some an Authenticate and \
            others a Process): a list, tried in order, of {"name": ..., "when": an XPath test, "output": {...}} \
            or {"name": ..., "when": ..., "skip": "why"}. A record becomes the first kind whose test it passes; \
            the top-level "output" then holds only what every kind shares, and each kind's "output" adds its own \
            paths. Give every kind of record these records hold a kind; a record no kind matches is held for \
            relearning, as an unseen code is. A kind's "when" may compare with a string, e.g. \
            "$id = '4624'": it is the only place that may.
            - "time": {"from": the field that holds the record's time, exactly as written}. Stroom works out \
            how the time is written, its year and its time zone, and fills EventTime/TimeCreated, so do not \
            write that path, use no date functions, and do not change the time (no substring(), no digits of \
            your own). Where the date and the time are in separate fields, select both, e.g. \
            "(data[@name='date']/@value, data[@name='time']/@value)". Add "pattern" only when Stroom asks you \
            to choose.
            A value may not decide anything: no if/then/else, no some/every, and no comparison or contains(), \
            starts-with(), ends-with() or matches() with a string. Every decision about a code goes in a \
            table. Comparing with a number is allowed. Do not read a record's neighbours (no sibling, \
            preceding or following axes). Use only fields these records hold.""";

    private ComparisonHarness() {
    }

    /// The simple feeds of the plan's phase 1 that have a parser fixture, so that their records are the
    /// parser's real output. csv-mixed is left out: it has none, and its learned parser was the fault.
    static List<Feed> feeds() {
        return List.of(
                Feed.parsed("fixed-width", "fixed-width.ds3.xml", "fixed-width.log", 1, "fixed-width.events.xml"),
                Feed.parsed("csv-multiline", "csv-multiline.ds3.xml", "csv-multiline.csv", 1,
                        "csv-multiline.events.xml"),
                Feed.xml("windows-security", "windows-security.xml", 1, "windows-security.events.xml"),
                Feed.xml("nested-audit", "nested-audit.xml", 1, null),
                Feed.xml("nested-entries", "nested-entries.xml", 2, null),
                Feed.json("records-json", "records.json", 3, "records.events.xml"),
                Feed.json("records-jsonl", "records.jsonl", 1, "records.events.xml"),
                // Stroom's own demo feeds, with the events their content-pack translations make: records
                // whose date and time are separate fields, and JSON lines with a local time and an epoch
                new Feed("demo-csv-records", RecordSplit.split(resource(CORPUS + "demo-csv-records.xml"), 1),
                        CORPUS + "demo-csv-records.events.xml"),
                new Feed("demo-web-access", RecordSplit.split(new JsonStep().run(null,
                        resource(CORPUS + "demo-web-access.jsonl")).output(), 1),
                        CORPUS + "demo-web-access.events.xml"));
    }

    /// The question one arm is asked about one feed, with the sentence about unseen values.
    static String question(final Arm arm, final Feed feed) {
        return question(arm, feed, true, true);
    }

    /// The question one arm is asked about one feed.
    ///
    /// @param unseenRule Whether the rules end with [#UNSEEN_RULE]. The production question has no such
    ///                   sentence, so leaving it out measures what each arm does without being told.
    /// @param example    Whether the question has the worked VPN example. The example skips an event it
    ///                   has not seen, so it teaches that as surely as the sentence does; the production
    ///                   XSLT question has no example.
    static String question(final Arm arm, final Feed feed, final boolean unseenRule, final boolean example) {
        final StringBuilder question = new StringBuilder();
        question.append("Translate the records below into event-logging:3 events (version 3.0.0). Each record "
                        + "is given to the translation on its own, as the XML document shown.\n\n")
                .append("The output is <Events xmlns=\"event-logging:3\" xsi:schemaLocation=\"event-logging:3 "
                        + "file://event-logging-v3.0.0.xsd\" Version=\"3.0.0\">, ")
                .append(Templates.builtIn(Template.TARGET_STRUCTURE)).append("\n\n")
                .append(RULES).append(unseenRule
                        ? " " + UNSEEN_RULE
                        : "").append("\n\n");
        if (arm == Arm.MAPPING) {
            // The mapping arm is told what the language does with a value it has not seen, which is not
            // advice: it has no choice to make
            question.append(MAPPING_LANGUAGE).append("\n\n");
        } else {
            question.append(XSLT_LANGUAGE).append("\n\n");
        }
        if (example && arm == Arm.MAPPING) {
            question.append("A worked example, for a different feed (a VPN log):\n\n")
                    .append("Record:\n```xml\n").append(EXAMPLE_RECORD).append("\n```\n\nMapping:\n```json\n")
                    .append(resource("example-vpn.mapping.json").strip()).append("\n```\n\n");
        } else if (example) {
            question.append("A worked example, for a different feed (a VPN log):\n\n")
                    .append("Record:\n```xml\n").append(EXAMPLE_RECORD).append("\n```\n\nStylesheet:\n```xml\n")
                    .append(resource("example-vpn.xsl").strip()).append("\n```\n\n");
        }
        question.append("The records (").append(Math.min(SHOWN, feed.records().size())).append(" of ")
                .append(feed.records().size()).append("):\n\n");
        for (final String record : feed.records().subList(0, Math.min(SHOWN, feed.records().size()))) {
            question.append("```xml\n").append(record.strip()).append("\n```\n\n");
        }
        question.append(arm == Arm.MAPPING
                ? "Reply with the mapping only, as one JSON object in one fenced block."
                : "Reply with the stylesheet only, in one fenced block.");
        return question.toString();
    }

    /// Judges one reply.
    static Judged judge(final Arm arm, final Feed feed, final String reply) {
        final String text = extract(reply);
        final List<String> feedback = new ArrayList<>();
        final List<String> invented = new ArrayList<>();
        final String stylesheet;
        if (arm == Arm.MAPPING) {
            final MappingReader.Read read = MappingReader.read(text);
            final List<MappingProblem> problems = new ArrayList<>(read.problems());
            if (read.isMapping()) {
                problems.addAll(MappingValidator.validate(read.mapping(), PROFILE, AiXsltAllowList.hardCoded(),
                        feed.records(), FACTS.receivedMs()));
            }
            for (final MappingProblem problem : problems) {
                feedback.add(problem.toString());
                if (isInvented(problem.message())) {
                    invented.add(problem.toString());
                }
            }
            if (!problems.isEmpty()) {
                return new Judged(false, null, limit(feedback), invented);
            }
            stylesheet = EmbeddedMapping.embed(MappingCompiler.compile(
                    MappingValidator.settled(read.mapping(), feed.records(), FACTS.receivedMs()), PROFILE), text);
        } else {
            stylesheet = text;
        }
        feedback.addAll(LearnedStylesheetCheck.refusals(stylesheet, AiXsltAllowList.hardCoded()));
        if (!feedback.isEmpty()) {
            return new Judged(false, stylesheet, limit(feedback), invented);
        }
        final StandInXsltStep step = new StandInXsltStep(FACTS);
        final List<String> outputs = new ArrayList<>();
        final Set<String> errors = new LinkedHashSet<>();
        try (StepRunner.Prepared prepared = step.prepare(stylesheet)) {
            for (final String record : feed.records()) {
                final StepResult result = prepared.run(record);
                result.diagnostics().forEach(error -> errors.add(error.getMessage()));
                if (result.output() != null) {
                    outputs.add(result.output());
                }
            }
        }
        if (!errors.isEmpty()) {
            feedback.addAll(errors);
            return new Judged(false, stylesheet, limit(feedback), invented);
        }
        final String joined = RecordJoin.join(outputs);
        final SchemaConformanceScorer conformance = NODE.schemaConformanceScorer();
        final Optional<Score> score = conformance.score(null, new Attempted(XsltStep.ELEMENT_TYPE, false, "",
                new StepResult(joined, List.of()), null, stylesheet, FACTS), TARGET);
        if (score.isPresent() && score.get().value() < 1.0) {
            score.get().diagnostics().stream().map(StoredError::getMessage).forEach(feedback::add);
            return new Judged(false, stylesheet, limit(feedback), invented);
        }
        return new Judged(true, stylesheet, List.of(), invented);
    }

    /// Runs the marker check over a valid stylesheet.
    ///
    /// @return The score, or empty where the check found no field that decides anything, and so measured
    ///         nothing.
    static Optional<Score> markers(final Feed feed, final String stylesheet) {
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), stylesheet, feed.records());
        return new MarkerScorer().score(null, new Attempted(XsltStep.ELEMENT_TYPE, false, "",
                new StepResult("", List.of()), null, stylesheet, FACTS, rerun), null);
    }

    /// How many of a feed's records a valid stylesheet declares skipped or makes no event of. A translation
    /// that skips what its sample holds scores well on every other measure, so this is reported beside them.
    static int skipped(final Feed feed, final String stylesheet) {
        final StandInXsltStep step = new StandInXsltStep(FACTS);
        int skipped = 0;
        for (final String record : feed.records()) {
            final StepResult result = step.run(stylesheet, record);
            if (!result.passed() || events(result.output() == null
                    ? ""
                    : result.output()).isEmpty()) {
                skipped++;
            }
        }
        return skipped;
    }

    /// Whether a valid stylesheet makes the same events as the feed's reference, judged on what the feed
    /// decides rather than on the constants a person chose (a system's name, a generator, `Device/Name` or
    /// `Device/HostName`): each event's time, user, kind of detail, action and outcome.
    static Optional<Boolean> matchesReference(final Feed feed, final String stylesheet) {
        if (feed.reference() == null) {
            return Optional.empty();
        }
        final StandInXsltStep step = new StandInXsltStep(FACTS);
        final StringBuilder output = new StringBuilder();
        for (final String record : feed.records()) {
            output.append(step.run(stylesheet, record).output());
        }
        return Optional.of(cores(output.toString()).equals(cores(feed.referenceText())));
    }

    /// @return The text of a reply's one fenced block, or the reply itself where it has none.
    static String extract(final String reply) {
        final Matcher matcher = FENCED.matcher(reply == null
                ? ""
                : reply);
        return matcher.find()
                ? matcher.group(1)
                : (reply == null
                        ? ""
                        : reply.strip());
    }

    private static boolean isInvented(final String message) {
        return message.contains("is not part of") || message.contains("not yet part of the language")
               || message.contains("This is XSLT") || message.contains("may not hold a decision")
               || message.contains("may not be used");
    }

    private static List<String> limit(final List<String> feedback) {
        return List.copyOf(new LinkedHashSet<>(feedback)).subList(0, Math.min(MOST_FEEDBACK,
                new LinkedHashSet<>(feedback).size()));
    }

    /// The events in a document or documents, each as one line, whatever the indentation.
    static List<String> events(final String xml) {
        final List<String> events = new ArrayList<>();
        for (final String document : xml.split("(?=<\\?xml)")) {
            if (document.isBlank()) {
                continue;
            }
            try {
                final Element root = ConfinedXml.document(document.strip()).getDocumentElement();
                for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (child instanceof final Element event && "Event".equals(event.getLocalName())) {
                        events.add(line(event));
                    }
                }
            } catch (final Exception e) {
                return List.of("unreadable: " + e.getMessage());
            }
        }
        return events;
    }

    /// The part of each event that the feed decides: its time, user, kind of detail, action and outcome.
    static List<String> cores(final String xml) {
        final List<String> cores = new ArrayList<>();
        for (final String document : xml.split("(?=<\\?xml)")) {
            if (document.isBlank()) {
                continue;
            }
            try {
                final Element root = ConfinedXml.document(document.strip()).getDocumentElement();
                for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (child instanceof final Element event && "Event".equals(event.getLocalName())) {
                        cores.add(String.join(" | ", text(event, "TimeCreated"), userOf(event), detailOf(event),
                                text(event, "Action"), text(event, "Success")));
                    }
                }
            } catch (final Exception e) {
                return List.of("unreadable: " + e.getMessage());
            }
        }
        return cores;
    }

    private static String text(final Element element, final String name) {
        final NodeList found = element.getElementsByTagNameNS("*", name);
        return found.getLength() == 0
                ? ""
                : found.item(0).getTextContent().strip();
    }

    private static String userOf(final Element event) {
        final NodeList sources = event.getElementsByTagNameNS("*", "EventSource");
        return sources.getLength() == 0
                ? ""
                : text((Element) sources.item(0), "Id");
    }

    private static String detailOf(final Element event) {
        final NodeList details = event.getElementsByTagNameNS("*", "EventDetail");
        if (details.getLength() == 0) {
            return "";
        }
        for (Node child = details.item(0).getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof final Element branch
                && !Set.of("TypeId", "Description", "Classification", "Purpose").contains(branch.getLocalName())) {
                return branch.getLocalName();
            }
        }
        return "";
    }

    private static String line(final Element element) {
        final StringBuilder line = new StringBuilder(element.getLocalName()).append('(');
        boolean children = false;
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof final Element inner) {
                line.append(line(inner)).append(' ');
                children = true;
            }
        }
        if (!children) {
            line.append(element.getTextContent().strip().replaceAll("\\s+", " "));
        }
        return line.append(')').toString();
    }

    static String resource(final String name) {
        try (InputStream in = ComparisonHarness.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("No resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // --------------------------------------------------------------------------------


    /// What a model is asked to write.
    enum Arm {
        XSLT,
        MAPPING
    }


    // --------------------------------------------------------------------------------


    /// One feed: its records, one document each, and its reference events, if it has any.
    ///
    /// @param name      The feed's name.
    /// @param records   Its records, as the transform is given them.
    /// @param reference The scenario resource holding its reference events, or null.
    record Feed(String name, List<String> records, String reference) {

        /// @return The reference events: a scenario resource, or, where the name is a path, this module's.
        String referenceText() {
            return reference.startsWith("/")
                    ? resource(reference)
                    : Scenarios.resource(reference);
        }

        static Feed parsed(final String name,
                           final String parser,
                           final String data,
                           final int depth,
                           final String reference) {
            final String parsed = new DataSplitterStep(NODE.compiler())
                    .run(Scenarios.resource(parser), Scenarios.resource(data)).output();
            return new Feed(name, RecordSplit.split(parsed, depth), reference);
        }

        static Feed xml(final String name, final String data, final int depth, final String reference) {
            return new Feed(name, RecordSplit.split(Scenarios.resource(data), depth), reference);
        }

        static Feed json(final String name, final String data, final int depth, final String reference) {
            final String parsed = new JsonStep().run(null, Scenarios.resource(data)).output();
            return new Feed(name, RecordSplit.split(parsed, depth), reference);
        }
    }


    // --------------------------------------------------------------------------------


    /// How one reply was judged.
    ///
    /// @param valid      Whether it passed every check.
    /// @param stylesheet The stylesheet it is or compiled to, or null where it did not get that far.
    /// @param feedback   What to tell the model, where it is not valid.
    /// @param invented   The problems that come from constructs the language does not have.
    record Judged(boolean valid, String stylesheet, List<String> feedback, List<String> invented) {

    }
}
