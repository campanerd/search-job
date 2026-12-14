package br.com.searchjob.sync.itjobs;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

/**
 * Registers the ITJobs.pt source. Kept apart from {@code SyncConfiguration} so each
 * source has its own configuration.
 */
@Configuration
@EnableConfigurationProperties(ItJobsProperties.class)
class ItJobsConfiguration {

	@Bean
	ItJobsJobSource itJobsJobSource(ItJobsProperties properties, Clock clock, JsonMapper jsonMapper) {
		return new ItJobsJobSource(properties, clock, jsonMapper);
	}

}
