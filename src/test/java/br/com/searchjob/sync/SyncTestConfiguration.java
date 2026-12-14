package br.com.searchjob.sync;

import br.com.searchjob.sync.service.SyncExecutor;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * For tests of the sync: removes the real Meu Padrinho client from the context (so no
 * request can ever leave the machine), puts a {@link FakeJobSource} in its place and
 * replaces the background executor by a {@link ManualSyncExecutor}.
 */
@TestConfiguration
public class SyncTestConfiguration {

	@Bean
	static BeanDefinitionRegistryPostProcessor removeRealJobSources() {
		return (registry) -> registry.removeBeanDefinition("meuPadrinhoJobSource");
	}

	@Bean
	FakeJobSource fakeJobSource() {
		return new FakeJobSource();
	}

	@Bean
	@Primary
	ManualSyncExecutor manualSyncExecutor() {
		return new ManualSyncExecutor();
	}

}
