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

package stroom.learningflow.element;

import dev.langchain4j.exception.AuthenticationException;
import dev.langchain4j.exception.HttpException;
import dev.langchain4j.exception.InternalServerException;
import dev.langchain4j.exception.InvalidRequestException;
import dev.langchain4j.exception.RateLimitException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Tests that a model call refused for load is made again after a wait, and that every other failure is
/// thrown at once.
class TestModelBackoff {

    private final List<Long> slept = new ArrayList<>();
    private final ModelBackoff backoff = new ModelBackoff(slept::add);

    @AfterEach
    void clearInterrupt() {
        // A test that interrupts the thread must not leave it interrupted for the next.
        Thread.interrupted();
    }

    /// Returns a call that fails with each of the given failures in turn, then returns "answer".
    private static Supplier<String> failing(final AtomicInteger calls, final RuntimeException... failures) {
        return () -> {
            final int call = calls.getAndIncrement();
            if (call < failures.length) {
                throw failures[call];
            }
            return "answer";
        };
    }

    @Test
    void aRateLimitedCallIsMadeAgainAfterAWait() {
        final AtomicInteger calls = new AtomicInteger();

        final String answer = backoff.call(failing(calls,
                new RateLimitException("429 too many requests"),
                new RateLimitException("429 too many requests")));

        assertThat(answer).isEqualTo("answer");
        assertThat(calls).hasValue(3);
        assertThat(slept).containsExactly(15_000L, 30_000L);
        assertThat(backoff.waitedMs()).isEqualTo(45_000L);
    }

    @Test
    void anOverloadedOrUnavailableProviderIsWaitedOutToo() {
        // langchain4j turns a 5xx into an InternalServerException whose cause holds the status.
        final AtomicInteger calls = new AtomicInteger();

        final String answer = backoff.call(failing(calls,
                new InternalServerException(new HttpException(529, "overloaded_error")),
                new InternalServerException(new HttpException(503, "unavailable"))));

        assertThat(answer).isEqualTo("answer");
        assertThat(slept).hasSize(2);
    }

    @Test
    void anyOtherFailureIsThrownAtOnce() {
        // Retrying a server error that is not about load, a bad request or a refused key would only spend
        // more, so each is thrown without a wait.
        final List<RuntimeException> failures = List.of(
                new InternalServerException(new HttpException(500, "internal error")),
                new InvalidRequestException(new HttpException(400, "bad request")),
                new AuthenticationException(new HttpException(401, "bad key")),
                new IllegalStateException("not a model failure at all"));

        for (final RuntimeException failure : failures) {
            final AtomicInteger calls = new AtomicInteger();
            assertThatThrownBy(() -> backoff.call(failing(calls, failure))).isSameAs(failure);
            assertThat(calls).describedAs(failure.toString()).hasValue(1);
        }
        assertThat(slept).isEmpty();
        assertThat(backoff.waitedMs()).isZero();
    }

    @Test
    void aCallStillRefusedAfterEveryWaitIsGivenUp() {
        final AtomicInteger calls = new AtomicInteger();
        final RateLimitException last = new RateLimitException("still limited");
        final RateLimitException[] refusals = new RateLimitException[ModelBackoff.WAITS.size() + 1];
        for (int i = 0; i < ModelBackoff.WAITS.size(); i++) {
            refusals[i] = new RateLimitException("limited " + i);
        }
        refusals[ModelBackoff.WAITS.size()] = last;

        assertThatThrownBy(() -> backoff.call(failing(calls, refusals))).isSameAs(last);
        assertThat(calls).hasValue(ModelBackoff.WAITS.size() + 1);
        assertThat(slept).containsExactlyElementsOf(ModelBackoff.WAITS.stream().map(Duration::toMillis).toList());
    }

    @Test
    void theWaitsFitWellInsideASessionsClaim() {
        // A session's claim is renewed before each question, not during one, so a question's waits must
        // leave room for the call itself within the default lease of ten minutes.
        final Duration total = ModelBackoff.WAITS.stream().reduce(Duration.ZERO, Duration::plus);

        assertThat(total).isLessThan(Duration.ofMinutes(5));
    }

    @Test
    void aWaitInterruptedByStoppingTheJobEndsWithTheRefusal() {
        final RateLimitException refusal = new RateLimitException("limited");
        final ModelBackoff interrupted = new ModelBackoff(millis -> {
            throw new InterruptedException();
        });
        final AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> interrupted.call(failing(calls, refusal))).isSameAs(refusal);
        assertThat(calls).hasValue(1);
        assertThat(Thread.currentThread().isInterrupted()).describedAs("the interrupt is kept").isTrue();
        assertThat(interrupted.waitedMs()).isZero();
    }
}
