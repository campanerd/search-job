package br.com.searchjob.sync.freehire;

import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(FreehireProperties.class)
public class FreehireConfiguration {

	/**
	 * The names of the technologies already in the table are given to the source as a
	 * supplier (read at each search), so it can link only those and never create one.
	 */
	@Bean
	FreehireJobSource freehireJobSource(FreehireProperties properties, Clock clock, JsonMapper jsonMapper,
			TechnologyRepository technologyRepository) {
		return new FreehireJobSource(properties.withSafeInterval(), clock, jsonMapper,
				() -> technologyRepository.findAll().stream().map(Technology::getName).toList());
	}

}
