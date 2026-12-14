package br.com.searchjob.sync.himalayas;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(HimalayasProperties.class)
public class HimalayasConfiguration {

	@Bean
	HimalayasJobSource himalayasJobSource(HimalayasProperties properties, Clock clock, JsonMapper jsonMapper) {
		return new HimalayasJobSource(properties, clock, jsonMapper);
	}

}
