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

import stroom.learningflow.LearningFlowConfig;
import stroom.learningflow.learning.Advisors;
import stroom.learningflow.stage.Attempts;
import stroom.learningflow.stage.DeferredWorker;
import stroom.learningflow.stage.DeletedPipelines;
import stroom.learningflow.stage.Documents;
import stroom.learningflow.stage.Inputs;
import stroom.learningflow.stage.SessionScope;
import stroom.security.api.SecurityContext;
import stroom.task.api.ExecutorProvider;
import stroom.task.api.TaskContext;
import stroom.task.api.TaskContextFactory;
import stroom.task.api.ThreadPoolImpl;
import stroom.task.shared.ThreadPool;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;

import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.inject.Singleton;

import java.time.Clock;

/// The scheduled job *Learning Flow Deferred Learning*, which runs the background worker on this node.
///
/// A processing task never calls the model. When a stream cannot be translated, the task opens an
/// attempt that waits at its first question, and defers the stream. This job is what advances those
/// attempts, at whatever pace the model answers, without holding a processing task slot while it does.
///
/// It runs as the processing user, because it reads streams and documents on nobody's behalf, and writes
/// fragments and bindings just as an automatic promotion does.
///
/// Each run takes a bounded batch rather than everything waiting, and carries on up to
/// `deferredLearningConcurrency` of its sessions at once. Each session is a child task of the job, so it
/// shows in the server tasks list and can be stopped, and it runs in its own pipeline scope with its own
/// stage, because the components a stage uses (the error receiver, the stream held for the Stroom
/// functions, the fragment runner's output) are not safe to share between threads. Each attempt's claim on
/// its learner stops two nodes working on the same attempt at once.
@Singleton
public class DeferredLearning {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(DeferredLearning.class);
    private static final ThreadPool THREAD_POOL = new ThreadPoolImpl("Learning Flow Deferred Learning");

    private final Provider<StageFactory> stageFactory;
    private final Attempts attempts;
    private final Provider<PipelineStreamHeld> streamHeld;
    private final Documents documents;
    private final Inputs inputs;
    private final DeletedPipelines deletedPipelines;
    private final Advisors advisors;
    private final SecurityContext securityContext;
    private final TaskContextFactory taskContextFactory;
    private final ExecutorProvider executorProvider;
    private final Provider<LearningFlowConfig> configProvider;

    @Inject
    public DeferredLearning(final Provider<StageFactory> stageFactory,
                            final Attempts attempts,
                            final Provider<PipelineStreamHeld> streamHeld,
                            final Documents documents,
                            final Inputs inputs,
                            final DeletedPipelines deletedPipelines,
                            final Advisors advisors,
                            final SecurityContext securityContext,
                            final TaskContextFactory taskContextFactory,
                            final ExecutorProvider executorProvider,
                            final Provider<LearningFlowConfig> configProvider) {
        this.stageFactory = stageFactory;
        this.attempts = attempts;
        this.streamHeld = streamHeld;
        this.documents = documents;
        this.inputs = inputs;
        this.deletedPipelines = deletedPipelines;
        this.advisors = advisors;
        this.securityContext = securityContext;
        this.taskContextFactory = taskContextFactory;
        this.executorProvider = executorProvider;
        this.configProvider = configProvider;
    }

    /// Runs one pass: carries on a batch of the sessions awaiting the model, several at once, and returns
    /// when all of them have finished.
    public void exec() {
        final LearningFlowConfig config = configProvider.get();
        final int batchSize = config.getDeferredLearningBatchSize();
        final int concurrency = config.getDeferredLearningConcurrency();
        if (batchSize < concurrency) {
            LOGGER.warn("deferredLearningBatchSize ({}) is less than deferredLearningConcurrency ({}), so no more "
                        + "than {} sessions will learn at once", batchSize, concurrency, batchSize);
        }
        securityContext.asProcessingUser(() -> {
            final DeferredWorker worker = new DeferredWorker(sessionScope(taskContextFactory.current()), attempts,
                    documents, inputs, deletedPipelines, advisors, executorProvider.get(THREAD_POOL),
                    concurrency, Clock.systemUTC());
            final int carried = worker.advance(batchSize);
            if (carried > 0) {
                LOGGER.info(() -> LogUtil.message("Carried on {} attempt(s) awaiting the model", carried));
            }
        });
    }

    /// Runs each session as a child task of the job. A child task runs as the user it was created under, here
    /// the processing user, and in a pipeline scope of its own, so the stage and stream holder made inside it
    /// belong to that session alone. A candidate configuration is then compiled and run exactly as it is in
    /// a processing task, whose components also report through a pipeline-scoped error receiver.
    private SessionScope sessionScope(final TaskContext parent) {
        return (taskName, work) -> taskContextFactory.childContextResult(parent, taskName,
                taskContext -> work.carry(stageFactory.get().create(), streamHeld.get()));
    }
}
