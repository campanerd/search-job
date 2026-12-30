package br.com.searchjob.sync.apibr;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.support.TestTables;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The pass over the API BR jobs already saved. Invented titles; no network. */
@SpringBootTest
class ApiBrTitlePassTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private ApiBrTitlePass pass;

	private int sequence;

	@BeforeEach
	@AfterEach
	void cleanTables() {
		TestTables.clear(this.jdbcTemplate);
	}

	@Test
	void fillsTheLevelAndTheWorkModeAndASecondPassHasNothingToDo() {
		Job job = this.jobRepository.save(job("[Remoto] Desenvolvedor Java SR").build());

		assertThat(this.pass.fillPending()).isEqualTo(1);
		assertThat(this.pass.fillPending()).isZero();

		assertTraits(job, Level.SENIOR, WorkMode.REMOTE);
	}

	@Test
	void neverReplacesWhatTheSourceBrought() {
		Job withLevel = this.jobRepository.save(job("[Remoto] Dev Java SR").level(Level.MID).build());
		Job withMode = this.jobRepository.save(job("[Remoto] Dev Java SR").workMode(WorkMode.HYBRID).build());

		assertThat(this.pass.fillPending()).isEqualTo(2);

		assertTraits(withLevel, Level.MID, WorkMode.REMOTE);
		assertTraits(withMode, Level.SENIOR, WorkMode.HYBRID);
	}

	@Test
	void anAmbiguousOrSilentTitleStaysEmpty() {
		Job ambiguous = this.jobRepository.save(job("Dev Java JR E PL, remoto ou presencial").build());
		Job silent = this.jobRepository.save(job("Dev Java").build());

		assertThat(this.pass.fillPending()).isZero();

		assertTraits(ambiguous, null, null);
		assertTraits(silent, null, null);
	}

	@Test
	void otherSourcesAndClosedJobsAreNotRead() {
		Job otherSource = this.jobRepository.save(job("[Remoto] Dev Java SR").source(Source.HIMALAYAS).build());
		Job closed = this.jobRepository.save(job("[Remoto] Dev Java SR").active(false).build());

		assertThat(this.pass.fillPending()).isZero();

		assertTraits(otherSource, null, null);
		assertTraits(closed, null, null);
	}

	@Test
	void goesThroughEveryBlockEvenWhenTheNewestTitlesSayNothing() {
		Job oldest = this.jobRepository.save(job("Dev Java Pleno").build());
		List<Job> silent = IntStream.range(0, ApiBrTitlePass.BLOCK_SIZE)
			.mapToObj((i) -> job("Dev Java").build())
			.toList();
		this.jobRepository.saveAll(silent);

		assertThat(this.pass.fillPending()).isEqualTo(1);

		assertTraits(oldest, Level.MID, null);
	}

	private void assertTraits(Job saved, Level level, WorkMode workMode) {
		Job job = this.jobRepository.findById(saved.getId()).orElseThrow();
		assertThat(job.getLevel()).isEqualTo(level);
		assertThat(job.getWorkMode()).isEqualTo(workMode);
	}

	private Job.JobBuilder job(String title) {
		return Job.builder()
			.source(Source.API_BR)
			.externalId("exemplo-org/vagas-exemplo#" + (++this.sequence))
			.title(title)
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 12, 10, 12, 0));
	}

}
