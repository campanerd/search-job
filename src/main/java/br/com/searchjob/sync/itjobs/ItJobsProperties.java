package br.com.searchjob.sync.itjobs;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the ITJobs.pt client ({@code sync.itjobs.*}). Every value has a default, so
 * nothing is needed in {@code application.yml} except the key, which only comes from the
 * environment variable {@code ITJOBS_API_KEY}.
 *
 * @param baseUrl base address of the API
 * @param enabled whether the client may call the API at all; off by default, so no real
 * request is made until someone turns it on
 * @param apiKey the key ITJobs gives to each user; without it the client behaves as if it
 * were disabled. Never written in code, logs or tests with a real value
 * @param pageSize how many jobs to ask for in each page ({@code limit}); the API does not
 * say its maximum, so the default is cautious
 * @param maxPages most pages read in one search (the newest jobs come first)
 * @param minInterval minimum wait between two requests
 * @param maxRetries how many times to retry after a 429 (so the total of attempts is this
 * plus one)
 * @param retryBackoff wait after a 429 that has no Retry-After header
 * @param maxRetryWait longest wait the client accepts after a 429; if the API asks for
 * more, the call fails right away (the caller tries again in its next round)
 * @param requestTimeout timeout of each request
 */
@ConfigurationProperties("sync.itjobs")
public record ItJobsProperties(@DefaultValue("https://api.itjobs.pt") String baseUrl,
		@DefaultValue("false") boolean enabled, String apiKey, @DefaultValue("50") int pageSize,
		@DefaultValue("10") int maxPages, @DefaultValue("3s") Duration minInterval, @DefaultValue("3") int maxRetries,
		@DefaultValue("30s") Duration retryBackoff, @DefaultValue("2m") Duration maxRetryWait,
		@DefaultValue("20s") Duration requestTimeout) {

	public boolean hasApiKey() {
		return this.apiKey != null && !this.apiKey.isBlank();
	}

	/** The key never appears when the settings are printed. */
	@Override
	public String toString() {
		return "ItJobsProperties[baseUrl=" + this.baseUrl + ", enabled=" + this.enabled + ", apiKey="
				+ (hasApiKey() ? "***" : "(not set)") + ", pageSize=" + this.pageSize + ", maxPages=" + this.maxPages
				+ ", minInterval=" + this.minInterval + ", maxRetries=" + this.maxRetries + ", retryBackoff="
				+ this.retryBackoff + ", maxRetryWait=" + this.maxRetryWait + ", requestTimeout=" + this.requestTimeout
				+ "]";
	}

}
