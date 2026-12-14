package br.com.searchjob.sync.apibr;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Settings of the API BR client ({@code sync.api-br.*}). Every value has a default, so
 * nothing is needed in {@code application.yml}.
 *
 * @param baseUrl base address of the API (the client appends {@code /issues})
 * @param enabled whether the client may call the API at all; off by default, so no real
 * request is made until someone turns it on
 * @param lang value of the {@code lang} parameter
 * @param perPage page size; the API accepts up to 100, a larger value is cut to 100
 * @param maxPages most pages read in one call (a safety cap, whatever the headers say)
 * @param minInterval minimum wait between two requests
 * @param maxRetries how many times to retry after a 429 (so the total of attempts is this
 * plus one)
 * @param retryBackoff wait after a 429 that has no Retry-After header
 * @param maxRetryWait longest wait the client accepts after a 429; if the API asks for
 * more, the call fails right away (the caller tries again in its next round)
 * @param requestTimeout timeout of each request
 * @param repositories repositories to keep, as {@code owner/name}; empty means all
 * @param excludeRepositories repositories to drop, as {@code owner/name}; applied after
 * {@code repositories}
 */
@ConfigurationProperties("sync.api-br")
public record ApiBrProperties(@DefaultValue("https://apibr.com/vagas/api/v2") String baseUrl,
		@DefaultValue("false") boolean enabled, @DefaultValue("pt") String lang, @DefaultValue("100") int perPage,
		@DefaultValue("10") int maxPages, @DefaultValue("1s") Duration minInterval, @DefaultValue("3") int maxRetries,
		@DefaultValue("30s") Duration retryBackoff, @DefaultValue("2m") Duration maxRetryWait,
		@DefaultValue("20s") Duration requestTimeout, List<String> repositories, List<String> excludeRepositories) {

	public ApiBrProperties {
		perPage = Math.min(Math.max(perPage, 1), 100);
		maxPages = Math.max(maxPages, 1);
		repositories = (repositories == null) ? List.of() : List.copyOf(repositories);
		excludeRepositories = (excludeRepositories == null) ? List.of() : List.copyOf(excludeRepositories);
	}

}
