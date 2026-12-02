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

import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;

import dev.langchain4j.exception.HttpException;
import dev.langchain4j.exception.RateLimitException;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/// Calls the model again, after a wait, when the provider refuses a call for load rather than for anything
/// wrong with it: a rate limit (HTTP 429), or the provider being unavailable (503) or overloaded (529).
///
/// Several sessions learning at once on a node multiply the request rate, so a provider's rate limit is the
/// first thing they meet. Without this, a refused call would end the whole session as an error, losing every
/// turn it had paid for. Any other failure is thrown at once: retrying a bad request or a refused key would
/// only spend more.
///
/// The waits are fixed and add up to under four minutes, well inside the ten minutes of a session's claim,
/// which is renewed before every question rather than during one. The time spent waiting is counted, so that
/// a session's time budget can leave it out: a session should not run out of time because the provider was
/// busy.
final class ModelBackoff {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(ModelBackoff.class);

    /// The waits before each retry, in order. A call refused once more after the last is given up.
    static final List<Duration> WAITS = List.of(
            Duration.ofSeconds(15),
            Duration.ofSeconds(30),
            Duration.ofSeconds(60),
            Duration.ofSeconds(120));

    /// The HTTP statuses that mean the provider is refusing for load: too many requests, unavailable and
    /// overloaded (Anthropic's 529).
    private static final Set<Integer> LOAD_STATUSES = Set.of(429, 503, 529);

    private final Sleeper sleeper;
    private final AtomicLong waitedMs = new AtomicLong();

    /// Creates a back-off that waits on the calling thread.
    ModelBackoff() {
        this(Thread::sleep);
    }

    /// Creates a back-off that waits with the given sleeper, so that a test need not wait.
    ///
    /// @param sleeper Waits for the given number of milliseconds.
    ModelBackoff(final Sleeper sleeper) {
        this.sleeper = sleeper;
    }

    /// Makes the call, and makes it again after each of [#WAITS] for as long as the provider refuses it for
    /// load.
    ///
    /// @param call The model call.
    /// @param <T>  What the call returns.
    /// @return What the call returned.
    /// @throws RuntimeException The call's own failure, if it is not a refusal for load, or the last refusal
    ///                          once every wait has been used.
    <T> T call(final Supplier<T> call) {
        int retry = 0;
        while (true) {
            try {
                return call.get();
            } catch (final RuntimeException e) {
                if (retry >= WAITS.size() || !isRefusedForLoad(e)) {
                    throw e;
                }
                final Duration wait = WAITS.get(retry);
                retry++;
                final int attempt = retry;
                LOGGER.warn(() -> LogUtil.message("The model refused a call for load ({}); asking again in {} "
                                                  + "(retry {} of {})",
                        e.getMessage(), wait, attempt, WAITS.size()));
                pause(wait, e);
            }
        }
    }

    /// The milliseconds spent waiting so far, across every call made through this back-off.
    ///
    /// @return The time waited.
    long waitedMs() {
        return waitedMs.get();
    }

    /// Whether a failure is the provider refusing for load. langchain4j maps a 429 to a
    /// [RateLimitException], and a 5xx to an exception whose cause is the [HttpException] with the status,
    /// so the whole chain of causes is searched.
    ///
    /// @param failure The failure.
    /// @return True if it is a refusal for load.
    static boolean isRefusedForLoad(final Throwable failure) {
        Throwable cause = failure;
        while (cause != null) {
            if (cause instanceof RateLimitException) {
                return true;
            }
            if (cause instanceof final HttpException http && LOAD_STATUSES.contains(http.statusCode())) {
                return true;
            }
            if (cause.getCause() == cause) {
                return false;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private void pause(final Duration wait, final RuntimeException refusal) {
        try {
            sleeper.sleep(wait.toMillis());
            waitedMs.addAndGet(wait.toMillis());
        } catch (final InterruptedException interrupted) {
            // The job is being stopped. The refusal is what the session ends with, as it would have without
            // the retry.
            Thread.currentThread().interrupt();
            throw refusal;
        }
    }

    /// Waits for a number of milliseconds.
    @FunctionalInterface
    interface Sleeper {

        /// Waits.
        ///
        /// @param millis How long to wait.
        /// @throws InterruptedException If the thread is interrupted while it waits.
        void sleep(long millis) throws InterruptedException;
    }
}
