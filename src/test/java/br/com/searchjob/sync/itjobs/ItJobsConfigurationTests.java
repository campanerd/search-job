package br.com.searchjob.sync.itjobs;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.JobSourceException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class ItJobsConfigurationTests {

	@Autowired
	private ItJobsProperties properties;

	@Autowired
	private List<JobSource> jobSources;

	@Test
	void propertiesHaveDefaultsAndNoKey() {
		assertThat(this.properties.baseUrl()).isEqualTo("https://api.itjobs.pt");
		assertThat(this.properties.enabled()).isFalse();
		assertThat(this.properties.hasApiKey()).isFalse();
		assertThat(this.properties.pageSize()).isEqualTo(50);
		assertThat(this.properties.maxPages()).isEqualTo(10);
		assertThat(this.properties.minInterval()).isEqualTo(Duration.ofSeconds(3));
		assertThat(this.properties.maxRetries()).isEqualTo(3);
		assertThat(this.properties.retryBackoff()).isEqualTo(Duration.ofSeconds(30));
		assertThat(this.properties.maxRetryWait()).isEqualTo(Duration.ofMinutes(2));
		assertThat(this.properties.requestTimeout()).isEqualTo(Duration.ofSeconds(20));
	}

	@Test
	void itJobsSourceIsARegisteredJobSourceAndIsDisabledByDefault() {
		JobSource itJobs = this.jobSources.stream()
			.filter((jobSource) -> jobSource.source() == Source.ITJOBS)
			.findFirst()
			.orElseThrow();

		assertThat(itJobs).isInstanceOf(ItJobsJobSource.class);
		assertThatThrownBy(() -> itJobs.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("A fonte ITJobs.pt está desligada (sync.itjobs.enabled=false).");
	}

}
