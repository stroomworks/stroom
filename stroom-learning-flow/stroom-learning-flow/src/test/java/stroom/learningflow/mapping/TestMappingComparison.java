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

import stroom.learningflow.mapping.ComparisonHarness.Arm;
import stroom.learningflow.mapping.ComparisonHarness.Feed;
import stroom.learningflow.mapping.ComparisonHarness.Judged;
import stroom.learningflow.scenario.LiveAdvisor;
import stroom.learningflow.scoring.Score;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/// Phase 0.6 of the mapping language's plan: the same feeds, model and number of candidates given to an
/// XSLT question and to a mapping question, to see which a model writes better.
///
/// Each attempt is a short conversation: the question, the model's candidate, and, while the candidate fails
/// and candidates remain, the feedback and another candidate. The result is a report under
/// `build/live/mapping-comparison`, not a pass or fail: the test fails only if the harness breaks. It runs
/// only when the environment names a model endpoint (see [LiveAdvisor]).
///
/// - `LEARNING_FLOW_COMPARISON_ATTEMPTS`: attempts per feed per arm (default 5).
/// - `LEARNING_FLOW_COMPARISON_FEEDS`: a regular expression over feed names (default all).
/// - `LEARNING_FLOW_COMPARISON_THREADS`: conversations held at once (default 6).
/// - `LEARNING_FLOW_COMPARISON_UNSEEN_RULE`: `false` to leave out the sentence about unseen values, as the
///   production question does (default `true`). The results then go to `build/live/mapping-comparison-no-rule`.
/// - `LEARNING_FLOW_COMPARISON_EXAMPLE`: `false` to leave out the worked example, as the production XSLT
///   question does (default `true`).
/// - `LEARNING_FLOW_COMPARISON_ARMS`: a regular expression over the arms, `XSLT` and `MAPPING` (default both).
@EnabledIfEnvironmentVariable(named = LiveAdvisor.BASE_URL, matches = ".+")
class TestMappingComparison {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(TestMappingComparison.class);
    private static final int CANDIDATES = 3;
    private static final boolean UNSEEN_RULE = !"false".equalsIgnoreCase(
            System.getenv("LEARNING_FLOW_COMPARISON_UNSEEN_RULE"));
    private static final boolean EXAMPLE = !"false".equalsIgnoreCase(
            System.getenv("LEARNING_FLOW_COMPARISON_EXAMPLE"));
    private static final Path OUT = Paths.get("build", "live", "mapping-comparison"
                                                               + (UNSEEN_RULE
            ? ""
            : "-no-rule") + (EXAMPLE
            ? ""
            : "-no-example"));
    private static final String SYSTEM = "You write translations for Stroom, which turns security logs into "
                                         + "event-logging XML. Reply with exactly what is asked for, in one "
                                         + "fenced block, and nothing else.";

    @Test
    void compareTheTwoArms() throws Exception {
        final ChatModel model = LiveAdvisor.modelFromEnvironment().orElseThrow();
        final int attempts = number("LEARNING_FLOW_COMPARISON_ATTEMPTS", 5);
        final int threads = number("LEARNING_FLOW_COMPARISON_THREADS", 6);
        final Pattern feeds = Pattern.compile(Optional.ofNullable(System.getenv("LEARNING_FLOW_COMPARISON_FEEDS"))
                .filter(text -> !text.isBlank())
                .orElse(".*"));
        final Pattern arms = Pattern.compile(Optional.ofNullable(System.getenv("LEARNING_FLOW_COMPARISON_ARMS"))
                .filter(text -> !text.isBlank())
                .orElse(".*"));
        Files.createDirectories(OUT);
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final List<Future<Attempt>> futures = new ArrayList<>();
        for (final Feed feed : ComparisonHarness.feeds()) {
            if (!feeds.matcher(feed.name()).matches()) {
                continue;
            }
            for (final Arm arm : Arm.values()) {
                if (!arms.matcher(arm.name()).matches()) {
                    continue;
                }
                for (int i = 1; i <= attempts; i++) {
                    final int number = i;
                    futures.add(pool.submit(() -> attempt(model, arm, feed, number)));
                }
            }
        }
        final List<Attempt> results = new ArrayList<>();
        for (final Future<Attempt> future : futures) {
            results.add(future.get());
        }
        pool.shutdown();
        results.sort(Comparator.comparing(Attempt::feed).thenComparing(Attempt::arm).thenComparing(Attempt::number));
        final String report = report(results);
        Files.writeString(OUT.resolve("report.md"), report, StandardCharsets.UTF_8);
        LOGGER.info("\n{}", report);
        assertThat(results).isNotEmpty();
    }

    private static Attempt attempt(final ChatModel model, final Arm arm, final Feed feed, final int number) {
        final List<ChatMessage> messages = new ArrayList<>();
        messages.add(SystemMessage.from(SYSTEM));
        messages.add(UserMessage.from(ComparisonHarness.question(arm, feed, UNSEEN_RULE, EXAMPLE)));
        final StringBuilder transcript = new StringBuilder();
        long tokens = 0;
        int invented = 0;
        Judged judged = null;
        int candidates = 0;
        String error = null;
        try {
            while (candidates < CANDIDATES) {
                candidates++;
                final ChatResponse response = model.chat(messages);
                tokens += response.tokenUsage() == null
                        ? 0
                        : response.tokenUsage().totalTokenCount();
                final String reply = response.aiMessage().text();
                judged = ComparisonHarness.judge(arm, feed, reply);
                invented += judged.invented().size();
                transcript.append("## Candidate ").append(candidates).append("\n\n").append(reply).append("\n\n");
                if (judged.valid()) {
                    break;
                }
                transcript.append("### Feedback\n\n- ").append(String.join("\n- ", judged.feedback())).append("\n\n");
                messages.add(AiMessage.from(reply));
                messages.add(UserMessage.from("That candidate failed:\n- " + String.join("\n- ", judged.feedback())
                                              + "\n\nWrite it again, putting all of these right."));
            }
        } catch (final RuntimeException e) {
            error = e.getMessage();
            transcript.append("## Error\n\n").append(error).append("\n");
        }
        final boolean valid = judged != null && judged.valid();
        Optional<Score> markers = Optional.empty();
        boolean measured = false;
        Optional<Boolean> reference = Optional.empty();
        int skipped = 0;
        if (valid) {
            skipped = ComparisonHarness.skipped(feed, judged.stylesheet());
            markers = ComparisonHarness.markers(feed, judged.stylesheet());
            measured = markers.isPresent();
            reference = ComparisonHarness.matchesReference(feed, judged.stylesheet());
            transcript.append("## Marker check\n\n").append(markers.map(score -> String.valueOf(score.value()))
                    .orElse("nothing to measure")).append("\n\n");
            markers.ifPresent(score -> score.diagnostics().forEach(diagnostic -> transcript.append("- ")
                    .append(diagnostic.getMessage()).append('\n')));
        }
        write(feed.name() + "-" + arm.name().toLowerCase() + "-" + number + ".md", transcript.toString());
        return new Attempt(feed.name(), arm, number, valid, candidates, tokens, invented,
                markers.map(score -> score.diagnostics().size()).orElse(0), measured,
                reference.orElse(null), skipped, feed.records().size(), error);
    }

    /// Writes the report. An attempt the provider failed (an error rather than a reply) is counted apart and
    /// left out of every rate and median, so that provider trouble is not read as the model's.
    private static String report(final List<Attempt> results) {
        final StringBuilder report = new StringBuilder("# Mapping or XSLT: phase 0.6"
                                                       + (UNSEEN_RULE
                ? ""
                : ", without the sentence about unseen values")
                                                       + (EXAMPLE
                ? ""
                : ", without the worked example") + "\n\n")
                .append("Rates are over the attempts the provider answered; provider errors are counted apart.\n\n")
                .append("| Feed | Arm | Valid in ").append(CANDIDATES).append(" | Mean candidates | Marker findings "
                        + "(valid only) | Records skipped (valid only) | Matches reference | Median tokens | "
                        + "Invented constructs | Provider errors |\n")
                .append("|---|---|---|---|---|---|---|---|---|---|\n");
        final List<String> feeds = results.stream().map(Attempt::feed).distinct().toList();
        for (final String feed : feeds) {
            for (final Arm arm : Arm.values()) {
                final List<Attempt> all = results.stream()
                        .filter(attempt -> attempt.feed().equals(feed) && attempt.arm() == arm)
                        .toList();
                if (all.isEmpty()) {
                    continue;
                }
                final List<Attempt> rows = all.stream().filter(attempt -> attempt.error() == null).toList();
                final List<Attempt> valid = rows.stream().filter(Attempt::valid).toList();
                final List<Long> tokens = rows.stream().map(Attempt::tokens).sorted().toList();
                report.append("| ").append(feed).append(" | ").append(arm)
                        .append(" | ").append(valid.size()).append('/').append(rows.size())
                        .append(" | ").append(String.format("%.1f", rows.stream()
                                .mapToInt(Attempt::candidates).average().orElse(0)))
                        .append(" | ").append(valid.stream().mapToInt(Attempt::markerFindings).sum())
                        .append(" in ").append(valid.stream().filter(attempt -> attempt.markerFindings() > 0)
                                .count()).append('/').append(valid.stream().filter(Attempt::measured).count())
                        .append(" measured")
                        .append(" | ").append(valid.stream().mapToInt(Attempt::skipped).sum()).append(" of ")
                        .append(valid.stream().mapToInt(Attempt::records).sum())
                        .append(" | ").append(valid.stream().anyMatch(attempt -> attempt.reference() != null)
                                ? valid.stream().filter(attempt -> Boolean.TRUE.equals(attempt.reference())).count()
                                  + "/" + valid.size()
                                : "n/a")
                        .append(" | ").append(tokens.isEmpty()
                                ? "n/a"
                                : String.valueOf(tokens.get(tokens.size() / 2)))
                        .append(" | ").append(rows.stream().mapToInt(Attempt::invented).sum())
                        .append(" | ").append(all.size() - rows.size())
                        .append(" |\n");
            }
        }
        return report.toString();
    }

    private static void write(final String name, final String text) {
        try {
            Files.writeString(OUT.resolve(name), text, StandardCharsets.UTF_8);
        } catch (final IOException e) {
            LOGGER.warn(() -> LogUtil.message("Could not write {}: {}", name, e.getMessage()));
        }
    }

    private static int number(final String variable, final int fallback) {
        return Optional.ofNullable(System.getenv(variable))
                .filter(text -> !text.isBlank())
                .map(Integer::parseInt)
                .orElse(fallback);
    }

    /// One attempt's result.
    private record Attempt(String feed,
                           Arm arm,
                           int number,
                           boolean valid,
                           int candidates,
                           long tokens,
                           int invented,
                           int markerFindings,
                           boolean measured,
                           Boolean reference,
                           int skipped,
                           int records,
                           String error) {

    }
}
