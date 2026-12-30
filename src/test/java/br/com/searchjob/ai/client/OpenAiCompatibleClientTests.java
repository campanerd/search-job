package br.com.searchjob.ai.client;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the HTTP client against a local server that answers with invented JSON. Nothing
 * here ever reaches a real provider; the key is a made-up text.
 */
@Timeout(30)
class OpenAiCompatibleClientTests {

	private static final String KEY = "sk-test-SECRET-123";

	private static final String OK = """
			{"id": "x", "model": "provider-model-1",
			 "choices": [{"index": 0, "finish_reason": "stop",
			              "message": {"role": "assistant", "content": "{\\"answer\\": \\"ok\\"}"}}]}
			""";

	private static final AiRequest REQUEST = new AiRequest("system rules", "user task", true);

	private HttpServer server;

	private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();

	private final List<Received> received = new CopyOnWriteArrayList<>();

	private final List<Long> sleeps = new ArrayList<>();

	private ListAppender<ILoggingEvent> logs;

	private Logger clientLogger;

	private final List<OpenAiCompatibleClient> clients = new ArrayList<>();

	@BeforeEach
	void startServer() throws IOException {
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.server.createContext("/", this::handle);
		this.server.start();
		this.logs = new ListAppender<>();
		this.logs.start();
		this.clientLogger = (Logger) LoggerFactory.getLogger(OpenAiCompatibleClient.class);
		this.clientLogger.setLevel(Level.DEBUG);
		this.clientLogger.addAppender(this.logs);
	}

	/** Every client of a test is closed at the end of it. */
	private OpenAiCompatibleClient closedAfterTheTest(OpenAiCompatibleClient client) {
		this.clients.add(client);
		return client;
	}

	@AfterEach
	void stopServer() {
		this.clients.forEach(OpenAiCompatibleClient::close);
		this.server.stop(0);
		this.clientLogger.detachAppender(this.logs);
	}

	private record Reply(int status, String body, Map<String, String> headers, long delayMillis) {

		static Reply ok() {
			return new Reply(200, OK, Map.of(), 0);
		}

		static Reply of(int status, String body) {
			return new Reply(status, body, Map.of(), 0);
		}

		static Reply withHeader(int status, String name, String value) {
			return new Reply(status, "{\"error\": \"busy\"}", Map.of(name, value), 0);
		}

	}

	private record Received(String method, String path, String authorization, String contentType, String body) {

	}

	private void handle(HttpExchange exchange) throws IOException {
		String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		this.received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
				exchange.getRequestHeaders().getFirst("Authorization"),
				exchange.getRequestHeaders().getFirst("Content-Type"), body));
		Reply reply = this.replies.poll();
		if (reply == null) {
			reply = Reply.of(500, "{}");
		}
		if (reply.delayMillis() > 0) {
			try {
				Thread.sleep(reply.delayMillis());
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}
		reply.headers().forEach((name, value) -> exchange.getResponseHeaders().add(name, value));
		byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		try {
			exchange.sendResponseHeaders(reply.status(), bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		}
		catch (IOException ex) {
			// the client gave up (timeout test)
		}
		exchange.close();
	}

	private String baseUrl() {
		return "http://127.0.0.1:" + this.server.getAddress().getPort() + "/v1";
	}

	private AiProperties properties(boolean enabled, String key, Duration timeout, Duration retryMaxWait) {
		return new AiProperties(enabled, baseUrl(), "test-model", key, 200, timeout, 12000, 1234, 20, retryMaxWait);
	}

	private OpenAiCompatibleClient client() {
		return client(properties(true, KEY, Duration.ofSeconds(5), Duration.ofSeconds(10)));
	}

	private OpenAiCompatibleClient client(AiProperties properties) {
		return closedAfterTheTest(
				new OpenAiCompatibleClient(properties, JsonMapper.builder().build(), this.sleeps::add));
	}

	@Test
	void sendsAChatCompletionRequestAndReturnsTheTextAndTheModel() throws Exception {
		this.replies.add(Reply.ok());

		AiResponse response = client().complete(REQUEST);

		assertThat(response.text()).isEqualTo("{\"answer\": \"ok\"}");
		assertThat(response.model()).isEqualTo("provider-model-1");
		assertThat(this.received).hasSize(1);
		Received request = this.received.get(0);
		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.path()).isEqualTo("/v1/chat/completions");
		assertThat(request.authorization()).isEqualTo("Bearer " + KEY);
		assertThat(request.contentType()).isEqualTo("application/json");
		JsonNode body = JsonMapper.builder().build().readTree(request.body());
		assertThat(body.get("model").stringValue()).isEqualTo("test-model");
		assertThat(body.get("messages")).hasSize(2);
		assertThat(body.get("messages").get(0).get("role").stringValue()).isEqualTo("system");
		assertThat(body.get("messages").get(0).get("content").stringValue()).isEqualTo("system rules");
		assertThat(body.get("messages").get(1).get("role").stringValue()).isEqualTo("user");
		assertThat(body.get("messages").get(1).get("content").stringValue()).isEqualTo("user task");
		assertThat(body.get("temperature").doubleValue()).isLessThanOrEqualTo(0.3);
		assertThat(body.get("max_tokens").intValue()).isEqualTo(1234);
		assertThat(body.get("response_format").get("type").stringValue()).isEqualTo("json_object");
		// the model gets no tools
		assertThat(body.has("tools")).isFalse();
		assertThat(body.has("functions")).isFalse();
		// the key travels only in the header
		assertThat(request.body()).doesNotContain(KEY);
	}

	@Test
	void withoutJsonModeTheResponseFormatIsNotSent() throws Exception {
		this.replies.add(Reply.ok());

		client().complete(new AiRequest("s", "u", false));

		assertThat(JsonMapper.builder().build().readTree(this.received.get(0).body()).has("response_format")).isFalse();
	}

	@Test
	void usesTheConfiguredModelWhenTheResponseDoesNotNameOne() {
		this.replies.add(Reply.of(200, "{\"choices\": [{\"message\": {\"content\": \"hi\"}}]}"));

		assertThat(client().complete(REQUEST).model()).isEqualTo("test-model");
	}

	@Test
	void aBaseUrlWithATrailingSlashWorks() {
		this.replies.add(Reply.ok());

		client(new AiProperties(true, baseUrl() + "/", "m", KEY, 200, Duration.ofSeconds(5), 12000, 100, 20,
				Duration.ofSeconds(10)))
			.complete(REQUEST);

		assertThat(this.received.get(0).path()).isEqualTo("/v1/chat/completions");
	}

	@Test
	void whenTheAiIsOffOrHasNoKeyNothingIsSent() {
		assertThatThrownBy(
				() -> client(properties(false, KEY, Duration.ofSeconds(5), Duration.ofSeconds(10))).complete(REQUEST))
			.isInstanceOfSatisfying(AiException.class,
					(ex) -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		assertThatThrownBy(
				() -> client(properties(true, "  ", Duration.ofSeconds(5), Duration.ofSeconds(10))).complete(REQUEST))
			.isInstanceOfSatisfying(AiException.class,
					(ex) -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		assertThat(this.received).isEmpty();
	}

	@Test
	void retriesOnceAfterA429UsingRetryAfter() {
		this.replies.add(Reply.withHeader(429, "Retry-After", "3"));
		this.replies.add(Reply.ok());

		AiResponse response = client().complete(REQUEST);

		assertThat(response.text()).contains("ok");
		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).containsExactly(3000L);
	}

	@Test
	void waitsTwoSecondsWhenThereIsNoRetryAfter() {
		this.replies.add(Reply.of(503, "{}"));
		this.replies.add(Reply.ok());

		client().complete(REQUEST);

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).containsExactly(2000L);
	}

	@Test
	void aSecond429IsNotRetriedAndBecomes429ForTheCaller() {
		this.replies.add(Reply.withHeader(429, "Retry-After", "1"));
		this.replies.add(Reply.withHeader(429, "Retry-After", "1"));
		this.replies.add(Reply.ok());

		assertThatThrownBy(() -> client().complete(REQUEST)).isInstanceOfSatisfying(AiException.class, (ex) -> {
			assertThat(ex.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(ex.getMessage()).contains("excesso de requisições");
		});
		// one try, one retry, no loop: the third reply stays in the queue
		assertThat(this.received).hasSize(2);
		assertThat(this.replies).hasSize(1);
	}

	@Test
	void doesNotWaitWhenRetryAfterIsLongerThanTheLimit() {
		this.replies.add(Reply.withHeader(429, "Retry-After", "120"));
		this.replies.add(Reply.ok());

		assertThatThrownBy(() -> client().complete(REQUEST)).isInstanceOfSatisfying(AiException.class,
				(ex) -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
		assertThat(this.received).hasSize(1);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void aServerErrorIsRetriedOnceAndThenBecomes502() {
		this.replies.add(Reply.of(500, "{}"));
		this.replies.add(Reply.of(502, "{}"));

		assertThatThrownBy(() -> client().complete(REQUEST)).isInstanceOfSatisfying(AiException.class, (ex) -> {
			assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
			assertThat(ex.getMessage()).contains("HTTP 502");
		});
		assertThat(this.received).hasSize(2);
	}

	@Test
	void aClientErrorIsNotRetried() {
		this.replies.add(Reply.of(400, "{\"error\": \"bad\"}"));

		assertThatThrownBy(() -> client().complete(REQUEST)).isInstanceOfSatisfying(AiException.class, (ex) -> {
			assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
			assertThat(ex.getMessage()).contains("HTTP 400");
		});
		assertThat(this.received).hasSize(1);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void theKeyNeverAppearsInAnErrorMessageOrInTheLogs() {
		String echo = "{\"error\": {\"message\": \"Incorrect API key provided: " + KEY + "\"}}";
		this.replies.add(Reply.of(401, echo));
		this.replies.add(Reply.of(500, echo));
		this.replies.add(Reply.of(500, echo));
		this.replies.add(Reply.of(200, "not json " + KEY));

		List<String> messages = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			try {
				client().complete(REQUEST);
			}
			catch (AiException ex) {
				messages.add(ex.getMessage());
			}
		}

		assertThat(messages).hasSize(3);
		assertThat(messages.get(0)).contains("AI_API_KEY");
		assertThat(messages).noneMatch((message) -> message.contains(KEY));
		assertThat(this.logs.list).isNotEmpty();
		assertThat(this.logs.list).noneMatch((event) -> event.getFormattedMessage().contains(KEY));
		assertThat(properties(true, KEY, Duration.ofSeconds(5), Duration.ofSeconds(10)).toString()).doesNotContain(KEY)
			.contains("<hidden>");
	}

	@Test
	void aResponseThatIsNotTheExpectedShapeBecomes502() {
		String[] bodies = { "not json", "{}", "{\"choices\": []}", "{\"choices\": [{\"message\": {}}]}",
				"{\"choices\": [{\"message\": {\"content\": null}}]}",
				"{\"choices\": [{\"message\": {\"content\": \"  \"}}]}",
				"{\"choices\": [{\"finish_reason\": \"length\", \"message\": {\"content\": \"{\\\"a\\\": 1\"}}]}" };
		for (String body : bodies) {
			this.replies.add(Reply.of(200, body));
			assertThatThrownBy(() -> client().complete(REQUEST)).as(body)
				.isInstanceOfSatisfying(AiException.class, (ex) -> {
					assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
					assertThat(ex.getMessage()).contains("A IA devolveu");
				});
		}
	}

	@Test
	void aSlowProviderBecomes502() {
		this.replies.add(new Reply(200, OK, Map.of(), 1500));

		AiProperties slow = properties(true, KEY, Duration.ofMillis(300), Duration.ofSeconds(10));
		assertThatThrownBy(() -> client(slow).complete(REQUEST)).isInstanceOfSatisfying(AiException.class, (ex) -> {
			assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
			assertThat(ex.getMessage()).contains("limite de tempo");
		});
	}

	@Test
	void aProviderThatCannotBeReachedBecomes502() {
		AiProperties unreachable = new AiProperties(true, "http://127.0.0.1:1/v1", "m", KEY, 200, Duration.ofSeconds(2),
				12000, 100, 20, Duration.ofSeconds(10));

		assertThatThrownBy(() -> client(unreachable).complete(REQUEST)).isInstanceOfSatisfying(AiException.class,
				(ex) -> {
					assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
					assertThat(ex.getMessage()).doesNotContain(KEY);
				});
	}

	@Test
	void aKeyThatCannotBeAHeaderValueIsRejectedWithoutRepeatingIt() {
		AiProperties bad = properties(true, "bad\nkey-SECRET", Duration.ofSeconds(5), Duration.ofSeconds(10));

		assertThatThrownBy(() -> client(bad).complete(REQUEST)).isInstanceOfSatisfying(AiException.class,
				(ex) -> assertThat(ex.getMessage()).doesNotContain("SECRET"));
		assertThat(this.received).isEmpty();
	}

}
