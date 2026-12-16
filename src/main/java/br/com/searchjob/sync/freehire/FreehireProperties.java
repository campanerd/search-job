package br.com.searchjob.sync.freehire;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Settings of the freehire client ({@code sync.freehire.*}). Every value has a default.
 * The API is open (no key).
 *
 * @param baseUrl base address of the API
 * @param enabled whether the client may call the API at all; off by default, so no real
 * request is made until someone turns it on ({@code SYNC_FREEHIRE_ENABLED=true})
 * @param countries country codes searched, all in one request (comma separated)
 * @param pageSize how many jobs to ask per page ({@code limit}); a shorter page is the
 * last one
 * @param maxPages ceiling of pages read per search (the API only allows
 * {@code offset + limit} up to 10000, and a small ceiling keeps the use light)
 * @param maxAgeDays only jobs posted in the last days; 0 means no age filter
 * @param minInterval minimum wait between two requests; the API limits the use of
 * {@code offset} to 2 requests per second, so the client never goes below
 * {@link #MIN_INTERVAL_FLOOR} (see {@link #withSafeInterval()})
 * @param maxRetries how many times to retry after a 429 (so the total of attempts is this
 * plus one)
 * @param retryBackoff wait after a 429 that has no Retry-After header
 * @param maxRetryWait longest wait the client accepts after a 429; if the API asks for
 * more, the call fails right away (the caller tries again in its next round)
 * @param requestTimeout timeout of each request
 */
@ConfigurationProperties("sync.freehire")
public record FreehireProperties(@DefaultValue("https://freehire.me/api/v1") String baseUrl,
		@DefaultValue("false") boolean enabled, @DefaultValue( {
				"pt", "br" }) List<String> countries,
		@DefaultValue("100") int pageSize, @DefaultValue("3") int maxPages, @DefaultValue("60") int maxAgeDays,
		@DefaultValue("700ms") Duration minInterval, @DefaultValue("3") int maxRetries,
		@DefaultValue("30s") Duration retryBackoff, @DefaultValue("2m") Duration maxRetryWait,
		@DefaultValue("20s") Duration requestTimeout){

	/** Under this the API refuses requests that use {@code offset}. */
	public static final Duration MIN_INTERVAL_FLOOR = Duration.ofMillis(600);

	/**
	 * The same settings with the interval raised to the floor if it is lower, so a wrong
	 * value in the configuration can never make the client go faster than the API allows.
	 */
	public FreehireProperties withSafeInterval() {
		if (this.minInterval != null && this.minInterval.compareTo(MIN_INTERVAL_FLOOR) >= 0) {
			return this;
		}
		return new FreehireProperties(this.baseUrl, this.enabled, this.countries, this.pageSize, this.maxPages,
				this.maxAgeDays, MIN_INTERVAL_FLOOR, this.maxRetries, this.retryBackoff, this.maxRetryWait,
				this.requestTimeout);
	}

}
