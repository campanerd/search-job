package br.com.searchjob.ai;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Puts a {@link FakeAiClient} in place of the HTTP client of the AI, so no test reaches a
 * provider.
 */
@TestConfiguration
public class AiTestConfiguration {

	@Bean
	@Primary
	FakeAiClient fakeAiClient() {
		return new FakeAiClient();
	}

}
