package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiClient;
import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiProperties;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * The only door to the model for the AI features: refuses while the AI is off or has no
 * key (503), counts the daily quota (429) and then calls the client. The checks live here
 * and not in the client, so they apply to any {@link AiClient}.
 */
@Component
public class AiGateway {

	private final AiProperties properties;

	private final AiClient client;

	private final DailyQuota quota;

	public AiGateway(AiProperties properties, AiClient client, Clock clock) {
		this.properties = properties;
		this.client = client;
		this.quota = new DailyQuota(properties.maxRequestsPerDay(), clock);
	}

	public AiResponse ask(AiRequest request) {
		requireEnabled();
		if (!this.quota.tryAcquire()) {
			throw AiException.quotaExceeded(this.quota.limit());
		}
		return this.client.complete(request);
	}

	/** 503 when the AI is off or has no key. */
	public void requireEnabled() {
		if (!this.properties.configured()) {
			throw AiException.disabled();
		}
	}

	/** Most characters of free text to put in one request. */
	public int maxInputChars() {
		return this.properties.maxInputChars();
	}

	public String model() {
		return this.properties.model();
	}

	public DailyQuota quota() {
		return this.quota;
	}

}
