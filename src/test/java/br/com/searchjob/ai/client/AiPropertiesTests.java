package br.com.searchjob.ai.client;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiPropertiesTests {

	private static AiProperties bind(Map<String, String> values) {
		return new Binder(new MapConfigurationPropertySource(values)).bindOrCreate("ai", AiProperties.class);
	}

	@Test
	void theDefaultsKeepTheAiOffWithTheGroqModel() {
		AiProperties properties = bind(Map.of());

		assertThat(properties.enabled()).isFalse();
		assertThat(properties.configured()).isFalse();
		assertThat(properties.baseUrl()).isEqualTo("https://api.groq.com/openai/v1");
		assertThat(properties.model()).isEqualTo("openai/gpt-oss-120b");
		assertThat(properties.apiKey()).isEmpty();
		assertThat(properties.maxRequestsPerDay()).isEqualTo(200);
		assertThat(properties.maxInputChars()).isEqualTo(12000);
		assertThat(properties.maxAnswersPerJob()).isEqualTo(20);
		assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(60));
	}

	@Test
	void itIsConfiguredOnlyWithEnabledAndAKey() {
		assertThat(bind(Map.of("ai.enabled", "true")).configured()).isFalse();
		assertThat(bind(Map.of("ai.api-key", "k")).configured()).isFalse();
		assertThat(bind(Map.of("ai.enabled", "true", "ai.api-key", "k")).configured()).isTrue();
	}

	@Test
	void theKeyIsNotInToString() {
		AiProperties properties = bind(Map.of("ai.enabled", "true", "ai.api-key", "sk-very-secret"));

		assertThat(properties.toString()).doesNotContain("sk-very-secret").contains("<hidden>");
		assertThat(bind(Map.of()).toString()).contains("<empty>");
	}

	@Test
	void invalidValuesAreRejected() {
		assertThatThrownBy(() -> bind(Map.of("ai.max-requests-per-day", "0")))
			.hasRootCauseInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> bind(Map.of("ai.max-input-chars", "10")))
			.hasRootCauseInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> bind(Map.of("ai.max-answers-per-job", "0")))
			.hasRootCauseInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> bind(Map.of("ai.timeout", "0s")))
			.hasRootCauseInstanceOf(IllegalArgumentException.class);
	}

}
