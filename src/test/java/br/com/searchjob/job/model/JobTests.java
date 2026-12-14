package br.com.searchjob.job.model;

import br.com.searchjob.job.enums.Source;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class JobTests {

	private static final LocalDateTime BEFORE = LocalDateTime.of(2026, 12, 1, 8, 0);

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 13, 8, 0);

	@Test
	void markSeenRefreshesTheSyncDateAndNothingElse() {
		Job job = job(true);

		boolean deactivated = job.markSeen(NOW, true);

		assertThat(deactivated).isFalse();
		assertThat(job.getSyncedAt()).isEqualTo(NOW);
		assertThat(job.isActive()).isTrue();
		assertThat(job.getTitle()).isEqualTo("Java developer");
		assertThat(job.getExternalId()).isEqualTo("A1");
	}

	@Test
	void markSeenAsClosedDeactivatesAndSaysSo() {
		Job job = job(true);

		assertThat(job.markSeen(NOW, false)).isTrue();
		assertThat(job.isActive()).isFalse();
	}

	@Test
	void markSeenOnAnInactiveJobDoesNotCountAsDeactivation() {
		Job job = job(false);

		assertThat(job.markSeen(NOW, false)).isFalse();
		assertThat(job.isActive()).isFalse();
	}

	@Test
	void markSeenAsOpenReactivatesAJobThatWasClosed() {
		Job job = job(false);

		assertThat(job.markSeen(NOW, true)).isFalse();
		assertThat(job.isActive()).isTrue();
	}

	private static Job job(boolean active) {
		return Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("A1")
			.title("Java developer")
			.active(active)
			.syncedAt(BEFORE)
			.build();
	}

}
