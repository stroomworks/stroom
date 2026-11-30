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

package stroom.ai.impl;

import stroom.cache.impl.CacheManagerImpl;
import stroom.credentials.api.HttpConfigResolver;
import stroom.credentials.api.StoredSecret;
import stroom.credentials.api.StoredSecrets;
import stroom.credentials.shared.AccessTokenSecret;
import stroom.credentials.shared.Credential;
import stroom.openai.shared.OpenAIModelDoc;
import stroom.security.api.SecurityContext;
import stroom.util.http.HttpClientConfiguration;
import stroom.util.jersey.HttpClientProvider;
import stroom.util.jersey.HttpClientProviderCache;
import stroom.util.json.JsonUtil;
import stroom.util.shared.http.HttpClientConfig;
import stroom.util.shared.time.SimpleDuration;
import stroom.util.shared.time.TimeUnit;
import stroom.util.time.SimpleDurationUtil;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.apache.hc.client5.http.classic.HttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Covers the HTTP client configuration a model's calls are made with. The model document's timeouts and
/// retries must be the ones in force: langchain4j otherwise imposes its own (60 seconds to read, 15 to
/// connect, two retries), so that a call taking longer than a minute failed after three tries, whatever
/// the document said.
class TestAiServiceImpl {

    private static final Duration DOC_READ_TIMEOUT = Duration.ofMinutes(30);
    private static final Duration DOC_CONNECT_TIMEOUT = Duration.ofSeconds(20);

    private final List<HttpClientConfiguration> callsMadeWith = new ArrayList<>();
    private FakeEndpoint endpoint;

    /// The regression: a chat call is made with the document's read and connect timeouts, not
    /// langchain4j's defaults of 60 and 15 seconds.
    @Test
    void chatModel_callsAreMadeWithTheDocumentsTimeouts() {
        final ChatModel chatModel = aiService().getChatModel(modelDoc(docHttpClientConfig(0)));

        assertThatThrownBy(() -> chatModel.chat("Hello"))
                .hasRootCauseInstanceOf(SocketTimeoutException.class);

        assertThat(callsMadeWith).hasSize(1);
        assertThat(callsMadeWith.getFirst().getTimeout().getDuration()).isEqualTo(DOC_READ_TIMEOUT);
        assertThat(callsMadeWith.getFirst().getConnectionTimeout().getDuration()).isEqualTo(DOC_CONNECT_TIMEOUT);
    }

    /// A call that times out is tried as many more times as the document's retries say, and no more:
    /// langchain4j's default would try it three times in all.
    @Test
    void chatModel_aFailedCallIsRetriedOnlyAsManyTimesAsTheDocumentSays() {
        final ChatModel chatModel = aiService().getChatModel(modelDoc(docHttpClientConfig(1)));

        assertThatThrownBy(() -> chatModel.chat("Hello"))
                .hasRootCauseInstanceOf(SocketTimeoutException.class);

        assertThat(callsMadeWith).hasSize(2);
        assertThat(callsMadeWith)
                .extracting(configuration -> configuration.getTimeout().getDuration())
                .containsOnly(DOC_READ_TIMEOUT);
    }

    /// A document with no HTTP client configuration gets the service's default read timeout of ten
    /// minutes, and no retries.
    @Test
    void chatModel_aDocumentWithNoHttpClientConfigurationGetsTheDefault() {
        final ChatModel chatModel = aiService().getChatModel(modelDoc(null));

        assertThatThrownBy(() -> chatModel.chat("Hello"))
                .hasRootCauseInstanceOf(SocketTimeoutException.class);

        assertThat(callsMadeWith).hasSize(1);
        assertThat(callsMadeWith.getFirst().getTimeout().getDuration()).isEqualTo(Duration.ofMinutes(10));
    }

    /// An embedding model is built the same way as a chat model, and had the same fault.
    @Test
    void embeddingModel_callsAreMadeWithTheDocumentsTimeoutsAndRetries() {
        final EmbeddingModel embeddingModel = aiService().getEmbeddingModel(modelDoc(docHttpClientConfig(0)));

        assertThatThrownBy(() -> embeddingModel.embed("Hello"))
                .hasRootCauseInstanceOf(SocketTimeoutException.class);

        assertThat(callsMadeWith).hasSize(1);
        assertThat(callsMadeWith.getFirst().getTimeout().getDuration()).isEqualTo(DOC_READ_TIMEOUT);
        assertThat(callsMadeWith.getFirst().getConnectionTimeout().getDuration()).isEqualTo(DOC_CONNECT_TIMEOUT);
    }

    /// Regression test for gh-6017. Now that the model document's timeouts are honoured, the default
    /// connection timeout must stay short so an unreachable model server is reported promptly, while the
    /// response timeout stays long enough for slow models.
    @Test
    void testDefaultHttpClientConfigTimeouts() {
        final HttpClientConfig config = aiService().getDefaultHttpClientConfig();

        assertThat(toDuration(config.getConnectionTimeout()))
                .isEqualTo(Duration.ofSeconds(30));
        assertThat(toDuration(config.getTimeout()))
                .isEqualTo(Duration.ofMinutes(10));
    }

    /// The default configuration is built once and reused.
    @Test
    void testDefaultHttpClientConfigIsReused() {
        final AiServiceImpl aiService = aiService();

        assertThat(aiService.getDefaultHttpClientConfig())
                .isSameAs(aiService.getDefaultHttpClientConfig());
    }

    /// The test asks the model for a one-token chat reply, which any OpenAI-compatible endpoint answers,
    /// rather than for the model list, which many do not offer.
    @Test
    void testModel_asksForAOneTokenChat() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_OK, chatCompletion("test-model"));

        final String message = endpoint.aiService().testModel(endpoint.modelDoc());

        assertThat(message).isEqualTo("Model 'test-model' answered a test chat at "
                                      + endpoint.baseUrl() + "/chat/completions.");
        assertThat(endpoint.requests()).hasSize(1);
        final RecordedRequest request = endpoint.requests().getFirst();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/v1/chat/completions");
        final JsonNode body = request.json();
        assertThat(body.path("model").asString()).isEqualTo("test-model");
        assertThat(body.path("max_tokens").asInt()).isEqualTo(1);
        assertThat(body.has("max_completion_tokens")).isFalse();
        assertThat(body.has("reasoning_effort")).isFalse();
        assertThat(body.path("messages")).hasSize(1);
        assertThat(body.path("messages").path(0).path("role").asString()).isEqualTo("user");
        assertThat(body.path("messages").path(0).path("content").asString()).isNotBlank();
        assertThat(request.authorization()).isNull();
    }

    /// Real calls send the document's reasoning effort, so the test does too: a model that rejects it
    /// should fail the test rather than pass it and then fail in use.
    @Test
    void testModel_sendsTheReasoningEffort() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_OK, chatCompletion("test-model"));

        endpoint.aiService().testModel(endpoint.modelDoc().copy().reasoningEffort("low").build());

        assertThat(endpoint.requests().getFirst().json().path("reasoning_effort").asString()).isEqualTo("low");
    }

    /// The API key goes in a bearer token, as it does for real calls.
    @Test
    void testModel_sendsTheApiKey() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_OK, chatCompletion("test-model"));
        final StoredSecrets storedSecrets = Mockito.mock(StoredSecrets.class);
        Mockito.when(storedSecrets.get("model-key")).thenReturn(new StoredSecret(
                Mockito.mock(Credential.class), new AccessTokenSecret("sk-test"), null));
        final SecurityContext securityContext = Mockito.mock(SecurityContext.class);
        Mockito.when(securityContext.useAsReadResult(Mockito.any()))
                .thenAnswer(invocation -> invocation.<Supplier<?>>getArgument(0).get());

        endpoint.aiService(storedSecrets, securityContext)
                .testModel(endpoint.modelDoc().copy().apiKey("model-key").build());

        assertThat(endpoint.requests().getFirst().authorization()).isEqualTo("Bearer sk-test");
    }

    /// OpenAI's reasoning models refuse `max_tokens`, so the test asks again with `max_completion_tokens`.
    @Test
    void testModel_retriesWithMaxCompletionTokensWhenAskedTo() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_BAD_REQUEST, """
                {"error": {"message": "Unsupported parameter: 'max_tokens' is not supported with this model. \
                Use 'max_completion_tokens' instead.", "type": "invalid_request_error"}}""");
        endpoint.reply(HttpURLConnection.HTTP_OK, chatCompletion("test-model"));

        final String message = endpoint.aiService().testModel(endpoint.modelDoc());

        assertThat(message).startsWith("Model 'test-model' answered");
        assertThat(endpoint.requests()).hasSize(2);
        final JsonNode retry = endpoint.requests().get(1).json();
        assertThat(retry.path("max_completion_tokens").asInt()).isEqualTo(1);
        assertThat(retry.has("max_tokens")).isFalse();
    }

    /// Any other bad request is reported as it is, without a second try.
    @Test
    void testModel_otherBadRequestsAreNotRetried() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_BAD_REQUEST, """
                {"error": {"message": "text-embedding-3-small is not a chat model"}}""");

        assertThatThrownBy(() -> endpoint.aiService().testModel(endpoint.modelDoc()))
                .hasMessageContaining("returned 400")
                .hasMessageContaining("Check the model ID")
                .hasMessageContaining("embeddings or reranking")
                .hasMessageContaining("is not a chat model");
        assertThat(endpoint.requests()).hasSize(1);
    }

    /// A refused key is reported with a pointer to the API key.
    @Test
    void testModel_reportsAnUnauthorisedKey() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_UNAUTHORIZED, """
                {"error": {"message": "Incorrect API key provided"}}""");

        assertThatThrownBy(() -> endpoint.aiService().testModel(endpoint.modelDoc()))
                .hasMessageContaining("POST " + endpoint.baseUrl() + "/chat/completions returned 401")
                .hasMessageContaining("Check the API key")
                .hasMessageContaining("Incorrect API key provided");
    }

    /// A 404 could be a wrong base URL or a model the endpoint does not have.
    @Test
    void testModel_reportsNotFound() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_NOT_FOUND, """
                {"error": {"message": "The model `gpt-nope` does not exist"}}""");

        assertThatThrownBy(() -> endpoint.aiService().testModel(endpoint.modelDoc()))
                .hasMessageContaining("returned 404")
                .hasMessageContaining("Check the base URL and the model ID");
    }

    /// A 200 that is not a chat completion, such as a web page, is not a pass.
    @Test
    void testModel_aSuccessThatIsNotAChatCompletionFails() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_OK, "<html><body>Sign in</body></html>");

        assertThatThrownBy(() -> endpoint.aiService().testModel(endpoint.modelDoc()))
                .hasMessageContaining("returned 200 but not a chat completion")
                .hasMessageContaining("Sign in");
    }

    /// When the endpoint says another model answered, e.g. an alias resolved to a dated version, the test
    /// says so.
    @Test
    void testModel_saysWhichModelTheEndpointUsed() {
        final FakeEndpoint endpoint = startEndpoint();
        endpoint.reply(HttpURLConnection.HTTP_OK, chatCompletion("test-model-2026-01-01"));

        assertThat(endpoint.aiService().testModel(endpoint.modelDoc()))
                .endsWith("The endpoint says it was answered by 'test-model-2026-01-01'.");
    }

    /// The stub model answers without a connection, so nothing is sent.
    @Test
    void testModel_theStubNeedsNoConnection() {
        final FakeEndpoint endpoint = startEndpoint();

        final String message = endpoint.aiService()
                .testModel(endpoint.modelDoc().copy().modelId(AiServiceImpl.STUB_MODEL_ID).build());

        assertThat(message).contains("built-in stub");
        assertThat(endpoint.requests()).isEmpty();
    }

    @AfterEach
    void stopEndpoint() {
        if (endpoint != null) {
            endpoint.stop();
        }
    }

    // -----------------------------------------------------------------------------------------------

    private FakeEndpoint startEndpoint() {
        endpoint = FakeEndpoint.start();
        return endpoint;
    }

    private static String chatCompletion(final String model) {
        return """
                {"id": "chatcmpl-1", "object": "chat.completion", "model": "%s",
                 "choices": [{"index": 0, "message": {"role": "assistant", "content": "OK"},
                              "finish_reason": "length"}]}""".formatted(model);
    }

    private AiServiceImpl aiService() {
        return new AiServiceImpl(
                () -> null,
                () -> null,
                () -> null,
                new HttpConfigResolver(() -> null),
                this::recordingHttpClientCache,
                null,
                null,
                new CacheManagerImpl(),
                AiConfig::new);
    }

    /// Records the configuration of every call, then fails it as a model that answers too slowly does,
    /// so nothing is sent anywhere.
    private HttpClientProviderCache recordingHttpClientCache() {
        return new HttpClientProviderCache() {
            @Override
            public HttpClientProvider get(final HttpClientConfiguration httpClientConfiguration) {
                callsMadeWith.add(httpClientConfiguration);
                return failingProvider();
            }

            @Override
            public HttpClientProvider getAddressChecked(final HttpClientConfiguration httpClientConfiguration) {
                return get(httpClientConfiguration);
            }
        };
    }

    private static HttpClientProvider failingProvider() {
        throw new UncheckedIOException(new SocketTimeoutException("Read timed out"));
    }

    private static HttpClientConfig docHttpClientConfig(final int retries) {
        return HttpClientConfig
                .builder()
                .timeout(SimpleDuration.builder().time(30).timeUnit(TimeUnit.MINUTES).build())
                .connectionTimeout(SimpleDuration.builder().time(20).timeUnit(TimeUnit.SECONDS).build())
                .retries(retries)
                .build();
    }

    private static Duration toDuration(final SimpleDuration simpleDuration) {
        return SimpleDurationUtil.convertToStroomDuration(simpleDuration).getDuration();
    }

    private static OpenAIModelDoc modelDoc(final HttpClientConfig httpClientConfig) {
        return OpenAIModelDoc
                .builder()
                .uuid(UUID.randomUUID().toString())
                .name("Learning model")
                .modelId("test-model")
                .httpClientConfiguration(httpClientConfig)
                .build();
    }

    // -----------------------------------------------------------------------------------------------

    /// What the fake endpoint was sent.
    private record RecordedRequest(String method, String path, String authorization, String body) {

        private JsonNode json() {
            return JsonUtil.getMapper().readTree(body);
        }
    }

    /// An OpenAI-compatible endpoint on a local port that gives the replies it is told to, in order, and
    /// records what it was sent. Model tests go through a real HTTP client to it.
    private static final class FakeEndpoint {

        private final HttpServer server;
        private final Deque<Reply> replies = new ConcurrentLinkedDeque<>();
        private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();

        private FakeEndpoint(final HttpServer server) {
            this.server = server;
        }

        private static FakeEndpoint start() {
            try {
                final InetSocketAddress address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
                final HttpServer server = HttpServer.create(address, 0);
                final FakeEndpoint endpoint = new FakeEndpoint(server);
                server.createContext("/", endpoint::handle);
                server.start();
                return endpoint;
            } catch (final IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void handle(final HttpExchange exchange) throws IOException {
            final String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(new RecordedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    body));
            final Reply reply = Objects.requireNonNullElse(
                    replies.poll(),
                    new Reply(HttpURLConnection.HTTP_INTERNAL_ERROR, "No reply set"));
            final byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.code(), bytes.length);
            try (final OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(bytes);
            }
        }

        private void reply(final int code, final String body) {
            replies.add(new Reply(code, body));
        }

        private List<RecordedRequest> requests() {
            return requests;
        }

        private String baseUrl() {
            return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/v1";
        }

        private OpenAIModelDoc modelDoc() {
            return OpenAIModelDoc
                    .builder()
                    .uuid(UUID.randomUUID().toString())
                    .name("Test model")
                    .baseUrl(baseUrl())
                    .modelId("test-model")
                    .build();
        }

        private AiServiceImpl aiService() {
            return aiService(null, null);
        }

        private AiServiceImpl aiService(final StoredSecrets storedSecrets, final SecurityContext securityContext) {
            return new AiServiceImpl(
                    () -> null,
                    () -> null,
                    () -> storedSecrets,
                    new HttpConfigResolver(() -> null),
                    FakeEndpoint::realHttpClientCache,
                    securityContext,
                    null,
                    new CacheManagerImpl(),
                    AiConfig::new);
        }

        private static HttpClientProviderCache realHttpClientCache() {
            return new HttpClientProviderCache() {
                @Override
                public HttpClientProvider get(final HttpClientConfiguration httpClientConfiguration) {
                    final CloseableHttpClient httpClient = HttpClients.createDefault();
                    return new HttpClientProvider() {
                        @Override
                        public HttpClient get() {
                            return httpClient;
                        }

                        @Override
                        public void close() {
                            try {
                                httpClient.close();
                            } catch (final IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        }
                    };
                }

                @Override
                public HttpClientProvider getAddressChecked(final HttpClientConfiguration httpClientConfiguration) {
                    return get(httpClientConfiguration);
                }
            };
        }

        private void stop() {
            server.stop(0);
        }
    }

    private record Reply(int code, String body) {

    }
}
