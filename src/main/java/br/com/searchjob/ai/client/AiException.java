package br.com.searchjob.ai.client;

import org.springframework.http.HttpStatus;

/**
 * Failure of an AI feature. The message is written for the end user (in Portuguese) and
 * never carries the API key or the body that the provider answered.
 */
public class AiException extends RuntimeException {

	private final HttpStatus status;

	public AiException(HttpStatus status, String message) {
		super(message);
		this.status = status;
	}

	public AiException(HttpStatus status, String message, Throwable cause) {
		super(message, cause);
		this.status = status;
	}

	public HttpStatus getStatus() {
		return this.status;
	}

	/** 503: the AI is off or has no key. */
	public static AiException disabled() {
		return new AiException(HttpStatus.SERVICE_UNAVAILABLE,
				"A IA está desligada neste computador. Para usar este recurso, configure a variável de ambiente "
						+ "AI_API_KEY com a chave do provedor, ligue ai.enabled=true e reinicie o aplicativo.");
	}

	/** 429: the daily limit of the app was reached. */
	public static AiException quotaExceeded(int limit) {
		return new AiException(HttpStatus.TOO_MANY_REQUESTS, "O limite diário de " + limit
				+ " requisições à IA foi atingido. Tente novamente amanhã ou aumente ai.max-requests-per-day.");
	}

	/** 429: the user reached the daily limit of the USER role. */
	public static AiException userQuotaExceeded(int limit) {
		return new AiException(HttpStatus.TOO_MANY_REQUESTS,
				"Você já usou a IA " + limit + " vezes hoje, que é o limite diário. Tente de novo amanhã.");
	}

	/** 429: the provider refused for too many requests. */
	public static AiException providerRateLimited() {
		return new AiException(HttpStatus.TOO_MANY_REQUESTS,
				"O provedor de IA recusou o pedido por excesso de requisições. Aguarde alguns instantes e tente "
						+ "novamente.");
	}

	/** 502: the provider failed or did not answer. */
	public static AiException providerFailed(String reason) {
		return new AiException(HttpStatus.BAD_GATEWAY, "Não foi possível falar com a IA: " + reason);
	}

	/** 502: the provider answered, but not with what was asked. */
	public static AiException invalidResponse(String reason) {
		return new AiException(HttpStatus.BAD_GATEWAY,
				"A IA devolveu uma resposta que o sistema não conseguiu usar (" + reason + "). Tente novamente.");
	}

	/** 503: too many requests of this kind at the same time. */
	public static AiException busy(String message) {
		return new AiException(HttpStatus.SERVICE_UNAVAILABLE, message);
	}

	/** 422: the data needed for the feature is missing. */
	public static AiException unprocessable(String message) {
		return new AiException(HttpStatus.UNPROCESSABLE_ENTITY, message);
	}

	/** 400: the input is not acceptable. */
	public static AiException badRequest(String message) {
		return new AiException(HttpStatus.BAD_REQUEST, message);
	}

	/** 409: the request conflicts with what is stored. */
	public static AiException conflict(String message) {
		return new AiException(HttpStatus.CONFLICT, message);
	}

	/** 404: something the request points to does not exist. */
	public static AiException notFound(String message) {
		return new AiException(HttpStatus.NOT_FOUND, message);
	}

}
