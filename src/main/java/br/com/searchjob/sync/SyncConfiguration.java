package br.com.searchjob.sync;

import br.com.searchjob.sync.apibr.ApiBrJobSource;
import br.com.searchjob.sync.apibr.ApiBrProperties;
import br.com.searchjob.sync.meupadrinho.MeuPadrinhoJobSource;
import br.com.searchjob.sync.meupadrinho.MeuPadrinhoProperties;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties({ SyncProperties.class, MeuPadrinhoProperties.class, ApiBrProperties.class })
public class SyncConfiguration {

	@Bean
	Clock clock() {
		return Clock.systemDefaultZone();
	}

	@Bean
	MeuPadrinhoJobSource meuPadrinhoJobSource(MeuPadrinhoProperties properties, Clock clock, JsonMapper jsonMapper) {
		return new MeuPadrinhoJobSource(properties, clock, jsonMapper);
	}

	@Bean
	ApiBrJobSource apiBrJobSource(ApiBrProperties properties, Clock clock, JsonMapper jsonMapper,
			TechnologyRepository technologyRepository) {
		// The names already in the table (read at each search), so the source links only
		// those and never creates a technology from an unknown label
		return new ApiBrJobSource(properties, clock, jsonMapper,
				() -> technologyRepository.findAll().stream().map(Technology::getName).toList());
	}

}
