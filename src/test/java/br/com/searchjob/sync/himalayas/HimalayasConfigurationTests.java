package br.com.searchjob.sync.himalayas;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSourceException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class HimalayasConfigurationTests {

	@Autowired
	private HimalayasProperties properties;

	@Autowired
	private HimalayasJobSource jobSource;

	@Test
	void propertiesHaveDefaultsWithoutAnythingInApplicationYml() {
		assertThat(this.properties.baseUrl()).isEqualTo("https://himalayas.app/jobs/api");
		assertThat(this.properties.enabled()).isFalse();
		assertThat(this.properties.countries()).containsExactly("PT", "BR");
		assertThat(this.properties.excludeWorldwide()).isTrue();
		assertThat(this.properties.query()).isEqualTo("java");
		assertThat(this.properties.pageSize()).isEqualTo(20);
		assertThat(this.properties.firstPage()).isEqualTo(1);
		assertThat(this.properties.maxPages()).isEqualTo(10);
		assertThat(this.properties.minInterval()).isEqualTo(Duration.ofSeconds(2));
		assertThat(this.properties.maxRetries()).isEqualTo(3);
		assertThat(this.properties.retryBackoff()).isEqualTo(Duration.ofSeconds(30));
		assertThat(this.properties.maxRetryWait()).isEqualTo(Duration.ofMinutes(2));
		assertThat(this.properties.requestTimeout()).isEqualTo(Duration.ofSeconds(20));
		assertThat(this.properties.apiKey()).isNull();
	}

	@Test
	void himalayasSourceIsARegisteredBean() {
		assertThat(this.jobSource.source()).isEqualTo(Source.HIMALAYAS);
	}

	@Test
	void himalayasSourceIsDisabledByDefaultAndFailsWithoutCallingTheApi() {
		assertThatThrownBy(() -> this.jobSource.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("Himalayas source is disabled");
	}

	@Test
	void toStringNeverShowsTheKey() {
		HimalayasProperties withKey = new HimalayasProperties("https://x", true, List.of("PT"), true, "java", 20, 1, 10,
				Duration.ZERO, 3, Duration.ZERO, Duration.ZERO, Duration.ofSeconds(5), "segredo-inventado");

		assertThat(withKey.toString()).doesNotContain("segredo-inventado").contains("apiKey=***");
		assertThat(this.properties.toString()).contains("apiKey=none");
	}

}
