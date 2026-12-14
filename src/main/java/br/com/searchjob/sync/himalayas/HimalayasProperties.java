package br.com.searchjob.sync.himalayas;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Settings of the Himalayas client ({@code sync.himalayas.*}). Every value has a default,
 * so nothing is needed in {@code application.yml}.
 *
 * @param baseUrl base address of the API
 * @param enabled whether the client may call the API at all; off by default, so no real
 * request is made until someone turns it on
 * @param countries country codes searched, one search per country
 * @param excludeWorldwide whether to leave out the jobs open to the whole world
 * @param query search text used when the filter has no search term
 * @param pageSize how many jobs the API returns in a full page; a shorter page is the
 * last one
 * @param firstPage number of the first page (the API counts from 1; not confirmed)
 * @param maxPages ceiling of pages read per country in one search
 * @param minInterval minimum wait between two requests
 * @param maxRetries how many times to retry after a 429 (so the total of attempts is this
 * plus one)
 * @param retryBackoff wait after a 429 that has no Retry-After header
 * @param maxRetryWait longest wait the client accepts after a 429; if the API asks for
 * more, the call fails right away (the caller tries again in its next round)
 * @param requestTimeout timeout of each request
 * @param apiKey optional free key of Himalayas; only from the environment variable
 * {@code SYNC_HIMALAYAS_APIKEY}, never written in a file
 */
@ConfigurationProperties("sync.himalayas")
public record HimalayasProperties(@DefaultValue("https://himalayas.app/jobs/api") String baseUrl,
		@DefaultValue("false") boolean enabled, @DefaultValue( {
				"PT", "BR" }) List<String> countries,
		@DefaultValue("true") boolean excludeWorldwide, @DefaultValue("java") String query,
		@DefaultValue("20") int pageSize, @DefaultValue("1") int firstPage, @DefaultValue("10") int maxPages,
		@DefaultValue("2s") Duration minInterval, @DefaultValue("3") int maxRetries,
		@DefaultValue("30s") Duration retryBackoff, @DefaultValue("2m") Duration maxRetryWait,
		@DefaultValue("20s") Duration requestTimeout, String apiKey){

	/** The key never appears in logs or messages. */
	@Override
	public String toString() {
		return "HimalayasProperties[baseUrl=" + this.baseUrl + ", enabled=" + this.enabled + ", countries="
				+ this.countries + ", apiKey=" + ((this.apiKey == null || this.apiKey.isBlank()) ? "none" : "***")
				+ "]";
	}

}
