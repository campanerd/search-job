package br.com.searchjob.sync.meupadrinho;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the Meu Padrinho client ({@code sync.meu-padrinho.*}). Every value has a
 * default, so nothing is needed in {@code application.yml}.
 *
 * @param baseUrl base address of the API
 * @param minInterval minimum wait between two requests
 * @param maxRetries how many times to retry after a 429 (so the total of attempts is this
 * plus one)
 * @param retryBackoff wait after a 429 that has no Retry-After header
 * @param requestTimeout timeout of each request
 */
@ConfigurationProperties("sync.meu-padrinho")
public record MeuPadrinhoProperties(@DefaultValue("https://meupadrinho.com.br/api") String baseUrl,
		@DefaultValue("3s") Duration minInterval, @DefaultValue("3") int maxRetries,
		@DefaultValue("30s") Duration retryBackoff, @DefaultValue("20s") Duration requestTimeout) {

}
