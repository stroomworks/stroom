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

import stroom.learningflow.learning.Question.Review;
import stroom.learningflow.learning.Question.Shown;
import stroom.learningflow.learning.ReviewReply.Objection;
import stroom.learningflow.learning.ReviewReply.Read;
import stroom.learningflow.mapping.EmbeddedMapping;
import stroom.learningflow.scenario.LiveAdvisor;
import stroom.learningflow.scoring.OutputRecords;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/// Measures the model's review (the `MODEL_REVIEW` check) on translations that have already been graded by
/// hand, as stage 7 of the stored advice plan asks: does the review name the faults a careful developer
/// found, and how often does it object to a translation graded good?
///
/// It reads a review pack (`LEARNING_FLOW_REVIEW_PACK`): a folder per feed, a folder per language under it
/// (`Mapping`, `XSLT`), each holding `corpus.jsonl` (the records the session was shown, as the parser cut
/// them, with what the translation made of each) and the translation (`mapping.json`, or `transform.xsl`).
/// Each is put to the model as the review's question, rendered by the built-in templates, with the built-in
/// review system text, and the reply is read as a session reads it ([ReviewReply#read]).
///
/// It differs from a review in a session, because the pack doesn't hold what a session has: it shows the
/// distinct records of the regression corpus, within the review's size budget, rather than the sample and
/// records from beyond it, so some records a session would show are missing; and it shows no check's
/// findings. It calls the model, so it runs only where the live harness's variables are set, and writes a
/// report and each question and reply to `build/live/review`. Optional: `LEARNING_FLOW_REVIEW_THREADS`,
/// the conversations held at once (default 6), and `LEARNING_FLOW_REVIEW_ONLY`, a regular expression over
/// `FEED/LANGUAGE` (default all).
@EnabledIfEnvironmentVariable(named = LiveAdvisor.BASE_URL, matches = ".+")
@EnabledIfEnvironmentVariable(named = TestReviewMeasurement.PACK, matches = ".+")
class TestReviewMeasurement {

    static final String PACK = "LEARNING_FLOW_REVIEW_PACK";

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(TestReviewMeasurement.class);
    private static final Path OUT = Paths.get("build", "live", "review");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final QuestionText WORDS = QuestionText.builtIn(null);
    /// The review's size budget for a Learning Flow with the default sample size limit, as `ModelReview`
    /// works it out: six times the limit.
    private static final long BUDGET = 6L * 8_192;

    @Test
    void theReviewOfEachGradedTranslation() throws Exception {
        final ChatModel model = LiveAdvisor.modelFromEnvironment().orElseThrow();
        final Path pack = Paths.get(System.getenv(PACK));
        final int threads = Integer.parseInt(Optional.ofNullable(System.getenv("LEARNING_FLOW_REVIEW_THREADS"))
                .orElse("6"));
        final String only = Optional.ofNullable(System.getenv("LEARNING_FLOW_REVIEW_ONLY")).orElse(".*");
        Files.createDirectories(OUT);
        final List<Path> translations;
        try (final Stream<Path> found = Files.walk(pack, 2)) {
            translations = found.filter(path -> Files.exists(path.resolve("corpus.jsonl")))
                    .filter(path -> name(path).matches(only))
                    .sorted()
                    .toList();
        }
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final List<Future<Measured>> futures = new ArrayList<>();
        for (final Path translation : translations) {
            futures.add(pool.submit(() -> measure(model, translation)));
        }
        final List<Measured> results = new ArrayList<>();
        for (final Future<Measured> future : futures) {
            results.add(future.get());
        }
        pool.shutdown();
        results.sort(Comparator.comparing(Measured::name));
        final String report = report(results);
        Files.writeString(OUT.resolve("report.md"), report, StandardCharsets.UTF_8);
        LOGGER.info("\n{}", report);
        assertThat(results).isNotEmpty();
    }

    // Asks the review of one translation and reads the reply, keeping both
    private static Measured measure(final ChatModel model, final Path translation) {
        final String name = name(translation);
        final Review review = review(translation);
        final String system = WORDS.system(review);
        final String question = WORDS.render(review);
        final Map<Integer, Integer> events = new LinkedHashMap<>();
        review.records().forEach(shown -> events.put(shown.number(), shown.events()));
        try {
            final ChatResponse response = model.chat(SystemMessage.from(system), UserMessage.from(question));
            final String reply = response.aiMessage().text();
            final Read read = ReviewReply.read(reply, events);
            write(name, system, question, reply, read);
            final long in = response.tokenUsage() == null
                    ? 0
                    : response.tokenUsage().inputTokenCount();
            final long out = response.tokenUsage() == null
                    ? 0
                    : response.tokenUsage().outputTokenCount();
            return new Measured(name, review.records().size(), question.length(), read, in, out, null);
        } catch (final RuntimeException e) {
            LOGGER.warn(() -> "The review of " + name + " could not be asked: " + e.getMessage());
            return new Measured(name, review.records().size(), question.length(), null, 0, 0, e.getMessage());
        }
    }

    // The review as near as the pack allows to how a session builds it: each record of the corpus once, in
    // the stream's order and numbered by its line where its text is known, with what the translation made of
    // it, within the session's size budget; and the translation as it was written
    private static Review review(final Path translation) {
        final List<String> input = lines(translation.resolve("input.txt"));
        final Map<String, Shown> distinct = new LinkedHashMap<>();
        int ordinal = 0;
        for (final String line : lines(translation.resolve("corpus.jsonl"))) {
            if (line.isBlank()) {
                continue;
            }
            final JsonNode entry = read(line);
            final String record = entry.get("record").asText();
            if (distinct.containsKey(record)) {
                continue;
            }
            ordinal++;
            final String output = entry.path("output").isTextual()
                    ? entry.get("output").asText()
                    : null;
            final int made = output == null
                    ? 0
                    : OutputRecords.parse(output).map(parsed -> parsed.records().size()).orElse(0);
            final String text = entry.path("text").asText("");
            final String first = text.lines().findFirst().orElse("");
            final int at = first.isBlank()
                    ? -1
                    : input.indexOf(first);
            distinct.put(record, new Shown(at < 0
                    ? ordinal
                    : at + 1, record, output, made, true));
        }
        final List<Shown> ordered = distinct.values().stream()
                .sorted(Comparator.comparingInt(Shown::number))
                .toList();
        final List<Shown> records = new ArrayList<>();
        long used = 0;
        for (final Shown shown : ordered) {
            if (used >= BUDGET && !records.isEmpty()) {
                break;
            }
            used += shown.record().length() + (shown.output() == null
                    ? 0
                    : shown.output().length());
            records.add(shown);
        }
        final Path mapping = translation.resolve("mapping.json");
        final boolean mapped = Files.exists(mapping);
        final String written = mapped
                ? text(mapping)
                : text(translation.resolve("transform.xsl"));
        final String language = mapped
                ? "a mapping, which Stroom compiles into a stylesheet"
                : "an XSLT stylesheet";
        // The compiled stylesheet of a mapping carries the mapping, which is what a session would show
        final String shown = mapped
                ? written
                : EmbeddedMapping.json(written).orElse(written);
        return new Review(1, records, language, shown, List.of(), List.of(), List.of());
    }

    // The report: each translation's verdict, objections and tokens, for grading against the faults found by
    // hand
    private static String report(final List<Measured> results) {
        final StringBuilder report = new StringBuilder("# The model's review of graded translations\n\n")
                .append("| Translation | Records shown | Question chars | Verdict | Blocking | Other | Left out "
                        + "| Input tokens | Output tokens |\n")
                .append("|---|---|---|---|---|---|---|---|---|\n");
        long in = 0;
        long out = 0;
        for (final Measured measured : results) {
            in += measured.inputTokens();
            out += measured.outputTokens();
            report.append("| ").append(measured.name()).append(" | ").append(measured.records()).append(" | ")
                    .append(measured.questionChars()).append(" | ");
            if (measured.error() != null) {
                report.append("not asked: ").append(measured.error().replace("|", "/")).append(" | | | | | |\n");
                continue;
            }
            final ReviewReply reply = measured.read().reply();
            if (reply == null) {
                report.append("unreadable: ").append(measured.read().problem()).append(" | | | | ")
                        .append(measured.inputTokens()).append(" | ").append(measured.outputTokens()).append(" |\n");
                continue;
            }
            final long blocking = reply.objections().stream().filter(Objection::blocking).count();
            report.append(reply.fails()
                            ? "fail"
                            : "pass").append(" | ").append(blocking).append(" | ")
                    .append(reply.objections().size() - blocking).append(" | ").append(reply.dropped())
                    .append(" | ").append(measured.inputTokens()).append(" | ").append(measured.outputTokens())
                    .append(" |\n");
        }
        report.append("\nTokens: ").append(in).append(" in, ").append(out).append(" out, over ")
                .append(results.size()).append(" reviews.\n");
        return report.toString();
    }

    private static void write(final String name,
                              final String system,
                              final String question,
                              final String reply,
                              final Read read) {
        final StringBuilder text = new StringBuilder("# ").append(name).append("\n\n## System\n\n").append(system)
                .append("\n\n## Question\n\n").append(question).append("\n\n## Reply\n\n").append(reply)
                .append("\n\n## As read\n\n");
        if (read.reply() == null) {
            text.append("Unreadable: ").append(read.problem()).append('\n');
        } else {
            text.append("Verdict: ").append(read.reply().fails()
                    ? "fail"
                    : "pass").append("\n\nSummary: ").append(read.reply().summary()).append("\n\n");
            for (final Objection objection : read.reply().objections()) {
                text.append("- ").append(objection.line()).append('\n');
            }
            text.append("\nLeft out: ").append(read.reply().dropped()).append('\n');
        }
        try {
            Files.writeString(OUT.resolve(name.replace('/', '-') + ".md"), text.toString(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String name(final Path translation) {
        return translation.getParent().getFileName() + "/" + translation.getFileName();
    }

    private static List<String> lines(final Path path) {
        try {
            return Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String text(final Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonNode read(final String line) {
        try {
            return JSON.readTree(line);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }


    // --------------------------------------------------------------------------------


    /// One translation's review.
    ///
    /// @param name          The feed and language, e.g. `NETFILTER/Mapping`.
    /// @param records       How many records the review was shown.
    /// @param questionChars How long the question was.
    /// @param read          The reply as read; null where the model could not be asked.
    /// @param inputTokens   The question's tokens.
    /// @param outputTokens  The reply's tokens.
    /// @param error         Why the model could not be asked; otherwise null.
    private record Measured(String name,
                            int records,
                            int questionChars,
                            Read read,
                            long inputTokens,
                            long outputTokens,
                            String error) {

    }
}
