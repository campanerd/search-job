package br.com.searchjob.sync.repository;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class SyncRunRepositoryTests {

	private static final LocalDateTime BASE = LocalDateTime.of(2026, 12, 13, 8, 0);

	@Autowired
	private SyncRunRepository repository;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	@AfterEach
	void cleanTable() {
		// o banco em memória é compartilhado entre as classes de teste
		this.repository.deleteAll();
	}

	@Test
	void savesARunAndFindsItById() {
		SyncRun saved = this.repository.saveAndFlush(new SyncRun(Source.MEU_PADRINHO, BASE));

		SyncRun found = this.repository.findById(saved.getId()).orElseThrow();

		assertThat(saved.getId()).isNotNull();
		assertThat(found.getSource()).isEqualTo(Source.MEU_PADRINHO);
		assertThat(found.getStatus()).isEqualTo(SyncStatus.RUNNING);
		assertThat(found.getStartedAt()).isEqualTo(BASE);
		assertThat(found.getFinishedAt()).isNull();
	}

	@Test
	void persistsCountersOverflowAndMessageOfASucceededRun() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, BASE);
		run.succeed(BASE.plusSeconds(20), 10, 10, 2, 1, true, "All jobs on the page were new");
		Long id = this.repository.saveAndFlush(run).getId();

		SyncRun found = this.repository.findById(id).orElseThrow();

		assertThat(found.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(found.getFinishedAt()).isEqualTo(BASE.plusSeconds(20));
		assertThat(found.getReadCount()).isEqualTo(10);
		assertThat(found.getNewCount()).isEqualTo(10);
		assertThat(found.getUpdatedCount()).isEqualTo(2);
		assertThat(found.getDeactivatedCount()).isEqualTo(1);
		assertThat(found.isOverflow()).isTrue();
		assertThat(found.getMessage()).isEqualTo("All jobs on the page were new");
	}

	@Test
	void persistsTheFailureMessage() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, BASE);
		run.fail(BASE.plusSeconds(5), "Source unavailable");
		Long id = this.repository.saveAndFlush(run).getId();

		SyncRun found = this.repository.findById(id).orElseThrow();

		assertThat(found.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(found.getMessage()).isEqualTo("Source unavailable");
		assertThat(found.isOverflow()).isFalse();
	}

	@Test
	void databaseDefaultsCountersToZeroAndOverflowToFalse() {
		this.jdbc.update("INSERT INTO sync_run (source, status, started_at) VALUES ('MEU_PADRINHO', 'RUNNING', ?)",
				java.sql.Timestamp.valueOf(BASE));

		SyncRun found = this.repository.findAll().get(0);

		assertThat(found.getReadCount()).isZero();
		assertThat(found.getNewCount()).isZero();
		assertThat(found.getUpdatedCount()).isZero();
		assertThat(found.getDeactivatedCount()).isZero();
		assertThat(found.isOverflow()).isFalse();
		assertThat(found.getMessage()).isNull();
		assertThat(found.getFinishedAt()).isNull();
	}

	@Test
	void storesSourceAndStatusAsTextAndOverflowAsInteger() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, BASE);
		run.succeed(BASE.plusSeconds(1), 1, 1, 0, 0, true, null);
		this.repository.saveAndFlush(run);

		String source = this.jdbc.queryForObject("SELECT source FROM sync_run", String.class);
		String status = this.jdbc.queryForObject("SELECT status FROM sync_run", String.class);
		Integer overflow = this.jdbc.queryForObject("SELECT overflow FROM sync_run", Integer.class);

		assertThat(source).isEqualTo("MEU_PADRINHO");
		assertThat(status).isEqualTo("SUCCEEDED");
		assertThat(overflow).isEqualTo(1);
	}

	@Test
	void findsTheLatestRunOfASourceAndBreaksTiesById() {
		this.repository.save(new SyncRun(Source.MEU_PADRINHO, BASE));
		SyncRun newest = this.repository.save(new SyncRun(Source.MEU_PADRINHO, BASE.plusHours(1)));
		SyncRun sameMomentLaterId = this.repository.save(new SyncRun(Source.MEU_PADRINHO, BASE.plusHours(1)));
		this.repository.flush();

		SyncRun found = this.repository.findFirstBySourceOrderByStartedAtDescIdDesc(Source.MEU_PADRINHO).orElseThrow();

		assertThat(newest.getId()).isLessThan(sameMomentLaterId.getId());
		assertThat(found.getId()).isEqualTo(sameMomentLaterId.getId());
	}

	@Test
	void findsNoLatestRunWhenThereIsNone() {
		assertThat(this.repository.findFirstBySourceOrderByStartedAtDescIdDesc(Source.MEU_PADRINHO)).isEmpty();
		assertThat(this.repository.findFirstBySourceAndStatusOrderByStartedAtDescIdDesc(Source.MEU_PADRINHO,
				SyncStatus.SUCCEEDED))
			.isEmpty();
	}

	@Test
	void findsTheLatestRunOfASourceWithAGivenStatus() {
		SyncRun oldSucceeded = new SyncRun(Source.MEU_PADRINHO, BASE);
		oldSucceeded.succeed(BASE.plusSeconds(10), 10, 1, 0, 0, false, null);
		SyncRun lastSucceeded = new SyncRun(Source.MEU_PADRINHO, BASE.plusDays(1));
		lastSucceeded.succeed(BASE.plusDays(1).plusSeconds(10), 10, 2, 0, 0, false, null);
		SyncRun failedLater = new SyncRun(Source.MEU_PADRINHO, BASE.plusDays(2));
		failedLater.fail(BASE.plusDays(2).plusSeconds(1), "boom");
		this.repository.saveAll(List.of(oldSucceeded, lastSucceeded, failedLater));
		this.repository.flush();

		SyncRun succeeded = this.repository
			.findFirstBySourceAndStatusOrderByStartedAtDescIdDesc(Source.MEU_PADRINHO, SyncStatus.SUCCEEDED)
			.orElseThrow();
		SyncRun failed = this.repository
			.findFirstBySourceAndStatusOrderByStartedAtDescIdDesc(Source.MEU_PADRINHO, SyncStatus.FAILED)
			.orElseThrow();

		assertThat(succeeded.getId()).isEqualTo(lastSucceeded.getId());
		assertThat(failed.getId()).isEqualTo(failedLater.getId());
		assertThat(this.repository.findFirstBySourceAndStatusOrderByStartedAtDescIdDesc(Source.MEU_PADRINHO,
				SyncStatus.RUNNING))
			.isEmpty();
	}

	@Test
	void listsAtMostTheTwentyMostRecentRunsNewestFirst() {
		for (int i = 0; i < 25; i++) {
			this.repository.save(new SyncRun(Source.MEU_PADRINHO, BASE.plusHours(i)));
		}
		this.repository.flush();

		List<SyncRun> recent = this.repository.findTop20ByOrderByStartedAtDescIdDesc();

		assertThat(recent).hasSize(20);
		assertThat(recent.get(0).getStartedAt()).isEqualTo(BASE.plusHours(24));
		assertThat(recent.get(19).getStartedAt()).isEqualTo(BASE.plusHours(5));
		assertThat(recent).extracting(SyncRun::getStartedAt).isSortedAccordingTo(java.util.Comparator.reverseOrder());
	}

	@Test
	void listsNothingWhenThereAreNoRuns() {
		assertThat(this.repository.findTop20ByOrderByStartedAtDescIdDesc()).isEmpty();
	}

	@Test
	void existsByStatusTellsWhetherARunIsInThatStatus() {
		assertThat(this.repository.existsByStatus(SyncStatus.RUNNING)).isFalse();

		this.repository.saveAndFlush(new SyncRun(Source.MEU_PADRINHO, BASE));

		assertThat(this.repository.existsByStatus(SyncStatus.RUNNING)).isTrue();
		assertThat(this.repository.existsByStatus(SyncStatus.SUCCEEDED)).isFalse();
		assertThat(this.repository.existsByStatus(SyncStatus.FAILED)).isFalse();
	}

}
