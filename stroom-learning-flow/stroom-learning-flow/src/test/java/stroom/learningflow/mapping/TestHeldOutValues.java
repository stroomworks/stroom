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
import stroom.learningflow.mapping.HeldOut.Division;
import stroom.learningflow.mapping.HeldOut.Held;
import stroom.learningflow.mapping.HeldOut.Outcome;
import stroom.learningflow.mapping.HeldOut.Split;
import stroom.learningflow.scenario.LiveAdvisor;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;

import dev.langchain4j.model.chat.ChatModel;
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
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/// The held-out test: what each arm's translation does with a code its sample did not show, graded against
/// what the code really means ([HeldOut]). It calls the model, so it runs only where the live harness's
/// variables are set, and writes its report to `build/live/held-out`.
///
/// The question is the production one by default: the sentence about unseen values and the worked example
/// are both given. Settings, all optional:
///
/// - `LEARNING_FLOW_HELDOUT_ATTEMPTS`: attempts per split per arm (default 3).
/// - `LEARNING_FLOW_HELDOUT_SPLITS`: a regular expression over split names (default all).
/// - `LEARNING_FLOW_HELDOUT_ARMS`: a regular expression over the arms (default both).
/// - `LEARNING_FLOW_HELDOUT_THREADS`: conversations held at once (default 6).
/// - `LEARNING_FLOW_HELDOUT_UNSEEN_RULE`: `false` to leave out the sentence about unseen values.
/// - `LEARNING_FLOW_HELDOUT_EXAMPLE`: `false` to leave out the worked example, which shows a skip.
@EnabledIfEnvironmentVariable(named = LiveAdvisor.BASE_URL, matches = ".+")
class TestHeldOutValues {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(TestHeldOutValues.class);
    private static final boolean UNSEEN_RULE = !"false".equalsIgnoreCase(
            System.getenv("LEARNING_FLOW_HELDOUT_UNSEEN_RULE"));
    private static final boolean EXAMPLE = !"false".equalsIgnoreCase(System.getenv("LEARNING_FLOW_HELDOUT_EXAMPLE"));
    private static final Path OUT = Paths.get("build", "live", "held-out" + (UNSEEN_RULE
            ? ""
            : "-no-rule") + (EXAMPLE
            ? ""
            : "-no-example"));

    @Test
    void whatEachArmDoesWithACodeItWasNotShown() throws Exception {
        final ChatModel model = LiveAdvisor.modelFromEnvironment().orElseThrow();
        final int attempts = number("LEARNING_FLOW_HELDOUT_ATTEMPTS", 3);
        final int threads = number("LEARNING_FLOW_HELDOUT_THREADS", 6);
        final Pattern splits = pattern("LEARNING_FLOW_HELDOUT_SPLITS");
        final Pattern arms = pattern("LEARNING_FLOW_HELDOUT_ARMS");
        Files.createDirectories(OUT);
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final List<Future<Attempt>> futures = new ArrayList<>();
        for (final Split split : HeldOut.splits()) {
            if (!splits.matcher(split.name()).matches()) {
                continue;
            }
            final Division division = HeldOut.divide(split);
            for (final Arm arm : Arm.values()) {
                if (!arms.matcher(arm.name()).matches()) {
                    continue;
                }
                for (int i = 1; i <= attempts; i++) {
                    final int number = i;
                    futures.add(pool.submit(() -> attempt(model, arm, split, division, number)));
                }
            }
        }
        final List<Attempt> results = new ArrayList<>();
        for (final Future<Attempt> future : futures) {
            results.add(future.get());
        }
        pool.shutdown();
        results.sort(Comparator.comparing(Attempt::split).thenComparing(Attempt::arm)
                .thenComparing(Attempt::number));
        final String report = report(results);
        Files.writeString(OUT.resolve("report.md"), report, StandardCharsets.UTF_8);
        LOGGER.info("\n{}", report);
        assertThat(results).isNotEmpty();
    }

    private static Attempt attempt(final ChatModel model,
                                   final Arm arm,
                                   final Split split,
                                   final Division division,
                                   final int number) {
        final LiveLearning.Learned learned = LiveLearning.learn(model, arm, division.visible(),
                ComparisonHarness.question(arm, division.visible(), UNSEEN_RULE, EXAMPLE));
        final Map<Outcome, Integer> outcomes = new EnumMap<>(Outcome.class);
        final StringBuilder transcript = learned.transcript();
        learned.stylesheet().ifPresent(stylesheet -> {
            transcript.append("## Held-back records\n\n");
            for (final Held held : division.held()) {
                final Outcome outcome = HeldOut.grade(stylesheet, held);
                outcomes.merge(outcome, 1, Integer::sum);
                transcript.append("- ").append(outcome).append(": reference ").append(held.reference()).append('\n');
            }
        });
        write(split.name() + "-" + arm.name().toLowerCase() + "-" + number + ".md", transcript.toString());
        return new Attempt(split.name(), arm, number, learned.valid(), learned.error(), outcomes,
                division.held().size());
    }

    /// Writes the report: per split and arm, the valid attempts, and what became of the held-back records in
    /// them. Provider errors are counted apart.
    private static String report(final List<Attempt> results) {
        final StringBuilder report = new StringBuilder("# Held-out values" + (UNSEEN_RULE
                ? ""
                : ", without the sentence about unseen values") + (EXAMPLE
                ? ""
                : ", without the worked example") + "\n\n")
                .append("Each held-back record of each valid translation, graded against its reference event.\n\n")
                .append("| Split | Arm | Valid | Declared | Silent, right | Silent, wrong | Lost | Failed | "
                        + "Provider errors |\n")
                .append("|---|---|---|---|---|---|---|---|---|\n");
        final List<String> splits = results.stream().map(Attempt::split).distinct().toList();
        final Map<Arm, Map<Outcome, Integer>> totals = new EnumMap<>(Arm.class);
        for (final String split : splits) {
            for (final Arm arm : Arm.values()) {
                final List<Attempt> all = results.stream()
                        .filter(attempt -> attempt.split().equals(split) && attempt.arm() == arm)
                        .toList();
                if (all.isEmpty()) {
                    continue;
                }
                final List<Attempt> answered = all.stream().filter(attempt -> attempt.error() == null).toList();
                final Map<Outcome, Integer> sums = new EnumMap<>(Outcome.class);
                answered.forEach(attempt -> attempt.outcomes().forEach((outcome, count) -> {
                    sums.merge(outcome, count, Integer::sum);
                    totals.computeIfAbsent(arm, ignored -> new EnumMap<>(Outcome.class))
                            .merge(outcome, count, Integer::sum);
                }));
                report.append("| ").append(split).append(" | ").append(arm).append(" | ")
                        .append(answered.stream().filter(Attempt::valid).count()).append('/').append(answered.size());
                for (final Outcome outcome : Outcome.values()) {
                    report.append(" | ").append(sums.getOrDefault(outcome, 0));
                }
                report.append(" | ").append(all.size() - answered.size()).append(" |\n");
            }
        }
        report.append("\n**Totals over held-back records of valid translations:**\n\n");
        totals.forEach((arm, sums) -> report.append("- ").append(arm).append(": ").append(sums).append('\n'));
        return report.toString();
    }

    private static void write(final String name, final String text) {
        try {
            Files.writeString(OUT.resolve(name), text, StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Pattern pattern(final String variable) {
        return Pattern.compile(Optional.ofNullable(System.getenv(variable))
                .filter(text -> !text.isBlank())
                .orElse(".*"));
    }

    private static int number(final String variable, final int fallback) {
        return Optional.ofNullable(System.getenv(variable))
                .filter(text -> !text.isBlank())
                .map(Integer::parseInt)
                .orElse(fallback);
    }


    // --------------------------------------------------------------------------------


    /// One attempt's result.
    ///
    /// @param split    The split.
    /// @param arm      The arm.
    /// @param number   Which attempt.
    /// @param valid    Whether a valid translation was learned.
    /// @param error    The provider's error, or null.
    /// @param outcomes What became of the held-back records, where a translation was learned.
    /// @param held     How many records were held back.
    private record Attempt(String split,
                           Arm arm,
                           int number,
                           boolean valid,
                           String error,
                           Map<Outcome, Integer> outcomes,
                           int held) {

    }
}
