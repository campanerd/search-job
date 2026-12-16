package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.service.SyncExecutor;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * For tests of the sync: removes every real job source client from the context (so no
 * request can ever leave the machine, whatever {@code SYNC_*_ENABLED} or API key is set
 * in the environment), puts a {@link FakeJobSource} in place of Meu Padrinho and a
 * disabled fake in place of each of the other sources (they are listed as disabled, as in
 * a fresh app), and replaces the background executor by a {@link ManualSyncExecutor}.
 */
@TestConfiguration
public class SyncTestConfiguration {

	/** The names of the beans of the real clients, one per source. */
	static final String[] REAL_JOB_SOURCES = { "meuPadrinhoJobSource", "himalayasJobSource", "apiBrJobSource",
			"freehireJobSource", "itJobsJobSource" };

	@Bean
	static BeanDefinitionRegistryPostProcessor removeRealJobSources() {
		return (registry) -> {
			for (String name : REAL_JOB_SOURCES) {
				registry.removeBeanDefinition(name);
			}
		};
	}

	@Bean
	FakeJobSource fakeJobSource() {
		return new FakeJobSource();
	}

	@Bean
	DisabledJobSource disabledHimalayas() {
		return new DisabledJobSource(Source.HIMALAYAS);
	}

	@Bean
	DisabledJobSource disabledApiBr() {
		return new DisabledJobSource(Source.API_BR);
	}

	@Bean
	DisabledJobSource disabledFreehire() {
		return new DisabledJobSource(Source.FREEHIRE);
	}

	@Bean
	DisabledJobSource disabledItJobs() {
		return new DisabledJobSource(Source.ITJOBS);
	}

	@Bean
	@Primary
	ManualSyncExecutor manualSyncExecutor() {
		return new ManualSyncExecutor();
	}

}
