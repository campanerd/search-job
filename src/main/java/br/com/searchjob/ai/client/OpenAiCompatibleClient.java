package br.com.searchjob.ai.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Client of the chat API of OpenAI ({@code POST <base-url>/chat/completions}), which many
 * providers copy (Groq, Gemini, OpenRouter...). It sends no tools: the model only reads
 * the messages and writes text.
 * <p>
 * After a 429 or a 5xx of the provider it tries once more, waiting what {@code
 * Retry-After} says (or two seconds) as long as that is not more than
 * {@code ai.retry-max-wait}; it never loops. The API key travels only in the
 * {@code Authorization} header: it is not logged and not part of any exception message,
 * and neither is the body that the provider answered with.
 */
public class OpenAiCompatibleClient implements AiClient, AutoCloseable {

	private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleClient.class);

	private static final Duration DEFAULT_RETRY_WAIT = Duration.ofSeconds(2);

	private static final double TEMPERATURE = 0.2;

	private final AiProperties properties;

	private final JsonMapper jsonMapper;

	private final Sleeper sleeper;

	private final HttpClient httpClient;

	public OpenAiCompatibleClient(AiProperties properties, JsonMapper jsonMapper) {
		this(properties, jsonMapper, Thread::sleep);
	}

	OpenAiCompatibleClient(AiProperties properties, JsonMapper jsonMapper, Sleeper sleeper) {
		this.properties = properties;
		this.jsonMapper = jsonMapper;
		this.sleeper = sleeper;
		this.httpClient = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
	}

	/**
	 * Releases the HTTP client; Spring calls it when the application stops. An open
	 * client holds a thread until it is garbage collected (on Windows, JDK 26 allows
	 * about 256 of them), and past the limit a request never returns, not even by
	 * timeout.
	 */
	@Override
	public void close() {
		this.httpClient.shutdownNow();
	}

	@Override
	public AiResponse complete(AiRequest request) {
		if (!this.properties.configured()) {
			throw AiException.disabled();
		}
		HttpRequest httpRequest = buildRequest(buildBody(request));
		HttpResponse<String> response = send(httpRequest);
		if (isRetryable(response.statusCode())) {
			Duration wait = retryWait(response);
			if (wait != null) {
				log.warn("AI provider answered {}; trying once more in {} ms", response.statusCode(), wait.toMillis());
				sleep(wait);
				response = send(httpRequest);
			}
		}
		int status = response.statusCode();
		if (status < 200 || status >= 300) {
			log.warn("AI provider answered with status {}", status);
			throw failure(status);
		}
		return parse(response.body());
	}

	private String buildBody(AiRequest request) {
		ObjectNode body = this.jsonMapper.createObjectNode();
		body.put("model", this.properties.model());
		ArrayNode messages = body.putArray("messages");
		messages.addObject().put("role", "system").put("content", request.system());
		messages.addObject().put("role", "user").put("content", request.user());
		body.put("temperature", TEMPERATURE);
		body.put("max_tokens", this.properties.maxOutputTokens());
		body.put("stream", false);
		if (request.json()) {
			body.putObject("response_format").put("type", "json_object");
		}
		return this.jsonMapper.writeValueAsString(body);
	}

	private HttpRequest buildRequest(String body) {
		try {
			String base = this.properties.baseUrl().strip().replaceAll("/+$", "");
			return HttpRequest.newBuilder(URI.create(base + "/chat/completions"))
				.timeout(this.properties.timeout())
				.header("Content-Type", "application/json")
				.header("Accept", "application/json")
				.header("Authorization", "Bearer " + this.properties.apiKey().strip())
				.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
				.build();
		}
		catch (IllegalArgumentException ex) {
			// The message of this exception can repeat the header value, so it is dropped
			throw AiException.providerFailed("o endereço (ai.base-url) ou a chave (AI_API_KEY) não é válido.");
		}
	}

	private HttpResponse<String> send(HttpRequest request) {
		try {
			return this.httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}
		catch (HttpTimeoutException ex) {
			throw AiException.providerFailed("a IA não respondeu dentro do limite de tempo (ai.timeout).");
		}
		catch (IOException ex) {
			log.warn("Could not reach the AI provider: {}", ex.getClass().getSimpleName());
			throw AiException.providerFailed("não consegui conectar ao provedor de IA.");
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw AiException.providerFailed("a chamada foi interrompida.");
		}
	}

	private static boolean isRetryable(int status) {
		return status == 429 || status == 500 || status == 502 || status == 503 || status == 504;
	}

	/** How long to wait before the single retry; null if it is not worth waiting. */
	private Duration retryWait(HttpResponse<String> response) {
		Duration wait = response.headers()
			.firstValue("Retry-After")
			.map(String::trim)
			.map(OpenAiCompatibleClient::parseSeconds)
			.orElse(DEFAULT_RETRY_WAIT);
		return (wait.compareTo(this.properties.retryMaxWait()) > 0) ? null : wait;
	}

	// Retry-After in seconds (the date form is not used by the providers; it falls back
	// to the default wait)
	private static Duration parseSeconds(String value) {
		try {
			double seconds = Double.parseDouble(value);
			return (seconds <= 0) ? Duration.ZERO : Duration.ofMillis((long) (seconds * 1000));
		}
		catch (NumberFormatException ex) {
			return DEFAULT_RETRY_WAIT;
		}
	}

	private void sleep(Duration wait) {
		try {
			this.sleeper.sleep(wait.toMillis());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw AiException.providerFailed("a chamada foi interrompida.");
		}
	}

	private static AiException failure(int status) {
		if (status == 429) {
			return AiException.providerRateLimited();
		}
		if (status == 401 || status == 403) {
			return AiException.providerFailed("o provedor recusou a chave de acesso (confira AI_API_KEY).");
		}
		return AiException.providerFailed("o provedor respondeu com o erro HTTP " + status + ".");
	}

	private AiResponse parse(String body) {
		JsonNode root;
		try {
			root = this.jsonMapper.readTree(body);
		}
		catch (JacksonException ex) {
			throw AiException.invalidResponse("o provedor não devolveu um JSON");
		}
		JsonNode choice = root.path("choices").path(0);
		if (choice.isMissingNode()) {
			throw AiException.invalidResponse("o provedor não devolveu nenhuma resposta");
		}
		if ("length".equals(text(choice.path("finish_reason")))) {
			throw AiException.invalidResponse("a resposta foi cortada por ser longa demais");
		}
		String content = text(choice.path("message").path("content"));
		if (content == null || content.isBlank()) {
			throw AiException.invalidResponse("a resposta veio vazia");
		}
		String model = text(root.path("model"));
		return new AiResponse(content, (model != null) ? model : this.properties.model());
	}

	private static String text(JsonNode node) {
		return (node != null && node.isString()) ? node.stringValue() : null;
	}

	/** Wait between the first try and the retry (replaced in the tests). */
	@FunctionalInterface
	interface Sleeper {

		void sleep(long millis) throws InterruptedException;

	}

}
