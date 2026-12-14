package br.com.searchjob.sync.himalayas;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = { "spring.datasource.url=jdbc:sqlite::memory:", "sync.himalayas.enabled=true",
		"sync.himalayas.countries=PT,BR,ES", "sync.himalayas.api-key=chave-inventada", "sync.schedule.enabled=false" })
class HimalayasConfigurationOverrideTests {

	@Autowired
	private HimalayasProperties properties;

	@Test
	void valuesCanBeOverriddenAndTheKeyBindsToTheApiKeyName() {
		assertThat(this.properties.enabled()).isTrue();
		assertThat(this.properties.countries()).containsExactly("PT", "BR", "ES");
		assertThat(this.properties.apiKey()).isEqualTo("chave-inventada");
	}

}
