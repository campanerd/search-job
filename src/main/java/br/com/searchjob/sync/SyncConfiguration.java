package br.com.searchjob.sync;

import br.com.searchjob.sync.meupadrinho.MeuPadrinhoJobSource;
import br.com.searchjob.sync.meupadrinho.MeuPadrinhoProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(MeuPadrinhoProperties.class)
public class SyncConfiguration {

	@Bean
	@ConditionalOnMissingBean
	Clock clock() {
		return Clock.systemDefaultZone();
	}

	@Bean
	MeuPadrinhoJobSource meuPadrinhoJobSource(MeuPadrinhoProperties properties, Clock clock, JsonMapper jsonMapper) {
		return new MeuPadrinhoJobSource(properties, clock, jsonMapper);
	}

}
