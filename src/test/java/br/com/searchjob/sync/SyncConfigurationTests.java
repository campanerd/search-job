package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.apibr.ApiBrJobSource;
import br.com.searchjob.sync.apibr.ApiBrProperties;
import br.com.searchjob.sync.meupadrinho.MeuPadrinhoJobSource;
import br.com.searchjob.sync.meupadrinho.MeuPadrinhoProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class SyncConfigurationTests {

	@Autowired
	private MeuPadrinhoProperties properties;

	@Autowired
	private ApiBrProperties apiBrProperties;

	@Autowired
	private List<JobSource> jobSources;

	private JobSource sourceOf(Source source) {
		return this.jobSources.stream().filter((candidate) -> candidate.source() == source).findFirst().orElseThrow();
	}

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
		assertThat(sourceOf(Source.MEU_PADRINHO)).isInstanceOf(MeuPadrinhoJobSource.class);
	}

	@Test
	void meuPadrinhoSourceIsDisabledByDefaultAndFailsWithoutCallingTheApi() {
		assertThatThrownBy(() -> sourceOf(Source.MEU_PADRINHO).fetchLatest(JobFilter.empty()))
			.isInstanceOf(JobSourceDisabledException.class)
			.hasMessage("Meu Padrinho source is disabled");
		assertThat(sourceOf(Source.MEU_PADRINHO).enabled()).isFalse();
	}

	@Test
	void apiBrPropertiesComeFromApplicationYmlAndAreOffByDefault() {
		assertThat(this.apiBrProperties.baseUrl()).isEqualTo("https://apibr.com/vagas/api/v2");
		assertThat(this.apiBrProperties.enabled()).isFalse();
		assertThat(this.apiBrProperties.lang()).isEqualTo("pt");
		assertThat(this.apiBrProperties.perPage()).isEqualTo(100);
		assertThat(this.apiBrProperties.maxPages()).isEqualTo(10);
		assertThat(this.apiBrProperties.minInterval()).isEqualTo(Duration.ofSeconds(1));
		assertThat(this.apiBrProperties.maxRetries()).isEqualTo(3);
		assertThat(this.apiBrProperties.retryBackoff()).isEqualTo(Duration.ofSeconds(30));
		assertThat(this.apiBrProperties.maxRetryWait()).isEqualTo(Duration.ofMinutes(2));
		assertThat(this.apiBrProperties.requestTimeout()).isEqualTo(Duration.ofSeconds(20));
		assertThat(this.apiBrProperties.repositories()).isEmpty();
		assertThat(this.apiBrProperties.excludeRepositories()).isEmpty();
	}

	@Test
	void apiBrSourceIsARegisteredJobSource() {
		assertThat(sourceOf(Source.API_BR)).isInstanceOf(ApiBrJobSource.class);
	}

	@Test
	void apiBrSourceIsDisabledByDefaultAndFailsWithoutCallingTheApi() {
		assertThatThrownBy(() -> sourceOf(Source.API_BR).fetchLatest(JobFilter.empty()))
			.isInstanceOf(JobSourceException.class)
			.hasMessage("API BR source is disabled");
	}

}
