package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The test setup of the sync must never leave a real client in the context: with every
 * source turned on and a key in the environment, a test could call the real API. Here
 * everything is turned on, and still only fakes exist.
 */
@SpringBootTest(properties = { "spring.datasource.url=jdbc:sqlite::memory:", "sync.meu-padrinho.enabled=true",
		"sync.himalayas.enabled=true", "sync.api-br.enabled=true", "sync.itjobs.enabled=true",
		"sync.freehire.enabled=true", "sync.itjobs.api-key=chave-inventada" })
@Import(SyncTestConfiguration.class)
class SyncTestConfigurationTests {

	@Autowired
	private List<JobSource> jobSources;

	@Test
	void noRealJobSourceIsInTheContextEvenWithEverySourceTurnedOn() {
		assertThat(this.jobSources).allSatisfy(
				(jobSource) -> assertThat(jobSource).isInstanceOfAny(FakeJobSource.class, DisabledJobSource.class));
		assertThat(this.jobSources).extracting(JobSource::source)
			.containsExactlyInAnyOrder(Source.MEU_PADRINHO, Source.HIMALAYAS, Source.API_BR, Source.ITJOBS,
					Source.FREEHIRE);
	}

	@Test
	void onlyTheFakeOfMeuPadrinhoIsEnabled() {
		assertThat(this.jobSources).filteredOn(JobSource::enabled)
			.extracting(JobSource::source)
			.containsExactly(Source.MEU_PADRINHO);
	}

}
