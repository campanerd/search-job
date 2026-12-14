package br.com.searchjob.sync;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class SyncPropertiesTests {

	@Autowired
	private SyncProperties properties;

	@Test
	void hasDefaultsWithoutAnythingInApplicationYml() {
		assertThat(this.properties.maxSearchesPerRun()).isEqualTo(20);
		assertThat(this.properties.abandonedAfter()).isEqualTo(Duration.ofMinutes(30));
	}

	@Test
	void rejectsALimitBelowOne() {
		assertThatThrownBy(() -> new SyncProperties(0, Duration.ofMinutes(30)))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
