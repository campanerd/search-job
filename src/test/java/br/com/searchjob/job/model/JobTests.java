package br.com.searchjob.job.model;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.profile.enums.ContractType;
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

	@Test
	void applyDetailsSetsTheDescriptionAndFillsOnlyWhatIsEmpty() {
		Job job = job(true);

		job.applyDetails("Full text", "https://x.example/a", "Santa Luzia", "MG", ContractType.CLT);

		assertThat(job.getDescription()).isEqualTo("Full text");
		assertThat(job.getUrl()).isEqualTo("https://x.example/a");
		assertThat(job.getCity()).isEqualTo("Santa Luzia");
		assertThat(job.getState()).isEqualTo("MG");
		assertThat(job.getContractType()).isEqualTo(ContractType.CLT);

		job.applyDetails("Other text", null, "Recife", "PE", ContractType.PJ);

		assertThat(job.getDescription()).isEqualTo("Other text");
		assertThat(job.getUrl()).isEqualTo("https://x.example/a");
		assertThat(job.getCity()).isEqualTo("Santa Luzia");
		assertThat(job.getContractType()).isEqualTo(ContractType.CLT);
	}

	@Test
	void applyDetailsWithoutTextSetsAnEmptyDescription() {
		Job job = job(true);

		job.applyDetails(null, null, null, null, null);

		assertThat(job.getDescription()).isEmpty();
		assertThat(job.getUrl()).isNull();
		assertThat(job.getSalaryMin()).isNull();
	}

	@Test
	void closeDeactivatesOnceAndSaysSo() {
		Job job = job(true);

		assertThat(job.close()).isTrue();
		assertThat(job.isActive()).isFalse();
		assertThat(job.close()).isFalse();
		assertThat(job.getSyncedAt()).isEqualTo(BEFORE);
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
