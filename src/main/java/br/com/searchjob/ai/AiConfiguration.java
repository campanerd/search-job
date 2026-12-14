package br.com.searchjob.ai;

import br.com.searchjob.ai.client.AiClient;
import br.com.searchjob.ai.client.AiProperties;
import br.com.searchjob.ai.client.OpenAiCompatibleClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiConfiguration {

	@Bean
	AiClient aiClient(AiProperties properties, JsonMapper jsonMapper) {
		return new OpenAiCompatibleClient(properties, jsonMapper);
	}

}
