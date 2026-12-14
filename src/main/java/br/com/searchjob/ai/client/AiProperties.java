package br.com.searchjob.ai.client;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the AI client ({@code ai.*}). Every value has a default. The AI is off by
 * default and the key comes only from the environment variable {@code AI_API_KEY}.
 *
 * @param enabled whether the AI features may call the provider at all
 * @param baseUrl base address of an OpenAI-compatible API (the client calls
 * {@code <baseUrl>/chat/completions})
 * @param model model name sent to the provider
 * @param apiKey key of the provider; never logged, never in an error message and not in
 * {@link #toString()}
 * @param maxRequestsPerDay most requests the app makes to the provider in one day; above
 * it the AI APIs answer 429
 * @param timeout timeout of each request to the provider
 * @param maxInputChars most characters of free text (job description, user texts) sent in
 * one request
 * @param maxOutputTokens most tokens the provider may generate (reasoning models spend
 * part of it thinking, so keep it generous)
 * @param maxAnswersPerJob most saved answer drafts of one user for one job
 * @param retryMaxWait longest wait accepted before the single retry after a 429 or 5xx of
 * the provider; if it asks for more, the call fails right away
 */
@ConfigurationProperties("ai")
public record AiProperties(@DefaultValue("false") boolean enabled,
		@DefaultValue("https://api.groq.com/openai/v1") String baseUrl,
		@DefaultValue("openai/gpt-oss-120b") String model, @DefaultValue("") String apiKey,
		@DefaultValue("200") int maxRequestsPerDay, @DefaultValue("60s") Duration timeout,
		@DefaultValue("12000") int maxInputChars, @DefaultValue("4000") int maxOutputTokens,
		@DefaultValue("20") int maxAnswersPerJob, @DefaultValue("10s") Duration retryMaxWait) {

	public AiProperties {
		if (maxRequestsPerDay < 1) {
			throw new IllegalArgumentException("ai.max-requests-per-day must be at least 1");
		}
		if (maxInputChars < 200) {
			throw new IllegalArgumentException("ai.max-input-chars must be at least 200");
		}
		if (maxOutputTokens < 1) {
			throw new IllegalArgumentException("ai.max-output-tokens must be at least 1");
		}
		if (maxAnswersPerJob < 1) {
			throw new IllegalArgumentException("ai.max-answers-per-job must be at least 1");
		}
		if (timeout == null || timeout.isZero() || timeout.isNegative()) {
			throw new IllegalArgumentException("ai.timeout must be positive");
		}
		if (retryMaxWait == null || retryMaxWait.isNegative()) {
			throw new IllegalArgumentException("ai.retry-max-wait must not be negative");
		}
		if (apiKey == null) {
			apiKey = "";
		}
	}

	/** True when the features may call the provider: turned on and with a key. */
	public boolean configured() {
		return this.enabled && !this.apiKey.isBlank();
	}

	@Override
	public String toString() {
		return "AiProperties[enabled=" + this.enabled + ", baseUrl=" + this.baseUrl + ", model=" + this.model
				+ ", apiKey=" + (this.apiKey.isBlank() ? "<empty>" : "<hidden>") + ", maxRequestsPerDay="
				+ this.maxRequestsPerDay + ", timeout=" + this.timeout + ", maxInputChars=" + this.maxInputChars
				+ ", maxOutputTokens=" + this.maxOutputTokens + ", maxAnswersPerJob=" + this.maxAnswersPerJob
				+ ", retryMaxWait=" + this.retryMaxWait + "]";
	}

}
