package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.meupadrinho.MeuPadrinhoJobSource;
import br.com.searchjob.sync.meupadrinho.MeuPadrinhoProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class SyncConfigurationTests {

	@Autowired
	private MeuPadrinhoProperties properties;

	@Autowired
	private MeuPadrinhoJobSource jobSource;

	@Test
	void propertiesHaveDefaultsWithoutAnythingInApplicationYml() {
		assertThat(this.properties.baseUrl()).isEqualTo("https://meupadrinho.com.br/api");
		assertThat(this.properties.enabled()).isFalse();
		assertThat(this.properties.minInterval()).isEqualTo(Duration.ofSeconds(3));
		assertThat(this.properties.maxRetries()).isEqualTo(3);
		assertThat(this.properties.retryBackoff()).isEqualTo(Duration.ofSeconds(30));
		assertThat(this.properties.maxRetryWait()).isEqualTo(Duration.ofMinutes(2));
		assertThat(this.properties.requestTimeout()).isEqualTo(Duration.ofSeconds(20));
	}

	@Test
	void meuPadrinhoSourceIsARegisteredJobSource() {
		assertThat(this.jobSource).isInstanceOf(MeuPadrinhoJobSource.class);
		assertThat(this.jobSource.source()).isEqualTo(Source.MEU_PADRINHO);
	}

	@Test
	void meuPadrinhoSourceIsDisabledByDefaultAndFailsWithoutCallingTheApi() {
		assertThatThrownBy(() -> this.jobSource.fetchLatest(JobFilter.empty()))
			.isInstanceOf(JobSourceDisabledException.class)
			.hasMessage("Meu Padrinho source is disabled");
		assertThat(this.jobSource.enabled()).isFalse();
	}

}
