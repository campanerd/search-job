package br.com.searchjob.sync.service;

import br.com.searchjob.ai.service.JobTechnologyEnricher;
import org.springframework.jdbc.core.JdbcTemplate;
import br.com.searchjob.support.TestTables;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.sync.FakeJobSource;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.SyncTestConfiguration;
import br.com.searchjob.sync.apibr.ApiBrTitlePass;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.Search;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SearchRepository;
import br.com.searchjob.sync.repository.SyncRunRepository;
import br.com.searchjob.technology.repository.TechnologyRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The worker alone, called directly with a fake source and its own limits.
 */
@SpringBootTest
@Import(SyncTestConfiguration.class)
class SyncWorkerTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private FakeJobSource source;

	@Autowired
	private SyncRunRepository runRepository;

	@Autowired
	private SearchRepository searchRepository;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private SyncJobWriter writer;

	@Autowired
	private DescriptionTechnologyLinker linker;

	@Autowired
	private ApiBrTitlePass titlePass;

	@Autowired
	private JobTechnologyEnricher enricher;

	@Autowired
	private Clock clock;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.source.reset();
	}

	@AfterEach
	void cleanTables() {
		TestTables.clear(this.jdbcTemplate);
	}

	@Test
	void aRunReadsTheTitleOfTheApiBrJobsAlreadySaved() {
		Job saved = this.jobRepository.save(Job.builder()
			.source(Source.API_BR)
			.externalId("exemplo-org/vagas-exemplo#1")
			.title("[Remoto] Desenvolvedor Java SR")
			.active(true)
			.syncedAt(LocalDateTime.now(this.clock))
			.build());
		SyncRun run = newRun();

		worker(20).run(run.getId(), this.source, List.of(JobFilter.empty()));

		Job job = this.jobRepository.findById(saved.getId()).orElseThrow();
		assertThat(job.getLevel()).isEqualTo(Level.SENIOR);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(this.runRepository.findById(run.getId()).orElseThrow().getMessage())
			.contains("Level or work mode read from titles: 1 saved job(s).");
	}

	@Test
	void searchesBeyondTheLimitAreSkippedAndTheRunSaysSo() {
		SyncRun run = newRun();
		List<JobFilter> filters = List.of(term("a"), term("b"), term("c"), term("d"), term("e"));

		worker(2).run(run.getId(), this.source, filters);

		assertThat(this.source.calls()).extracting(JobFilter::searchTerm).containsExactly("a", "b");
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getMessage())
			.isEqualTo("Searches made: 2. Search limit reached (2), 3 search(es) skipped.");
		assertThat(this.searchRepository.count()).isEqualTo(2);
	}

	@Test
	void equalFiltersCountOnceAgainstTheLimitAndAreSearchedOnce() {
		SyncRun run = newRun();
		// "Java" and "java " are the same search (the key lowercases and trims the term)
		List<JobFilter> filters = List.of(term("Java"), term("java "), term("sql"), term("JAVA"));

		worker(20).run(run.getId(), this.source, filters);

		assertThat(this.source.calls()).extracting(JobFilter::searchTerm).containsExactly("Java", "sql");
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getMessage()).isEqualTo("Searches made: 2.");
	}

	@Test
	void sameJobInTwoSearchesOfTheSameRunIsSavedAndCountedOnce() {
		// D2: the second search finds the job that the first one just saved; it is not
		// written again and is not counted as "updated"
		SyncRun run = newRun();
		this.source.alwaysRespondWith(new JobSearchResult(List.of(FakeJobSource.job("A1", "Java dev")), 1));

		worker(20).run(run.getId(), this.source, List.of(term("java"), term("backend")));

		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getReadCount()).isEqualTo(2);
		assertThat(finished.getNewCount()).isEqualTo(1);
		assertThat(finished.getUpdatedCount()).isZero();
		assertThat(this.jobRepository.count()).isEqualTo(1);
	}

	@Test
	void knownJobFoundByTwoSearchesIsCountedAsUpdatedOnce() {
		this.jobRepository.save(FakeJobSource.job("A1", "Java dev"));
		SyncRun run = newRun();
		this.source.alwaysRespondWith(new JobSearchResult(List.of(FakeJobSource.job("A1", "Java dev")), 1));

		worker(20).run(run.getId(), this.source, List.of(term("java"), term("backend")));

		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getReadCount()).isEqualTo(2);
		assertThat(finished.getNewCount()).isZero();
		assertThat(finished.getUpdatedCount()).isEqualTo(1);
	}

	@Test
	void jobThatWasNewInAnEarlierSearchOfTheRunStillCountsAsNewForTheOverflow() {
		SyncRun run = newRun();
		JobSearchResult truncated = new JobSearchResult(List.of(FakeJobSource.job("A1", "Java dev")), 500, Map.of(),
				true, List.of());
		this.source.alwaysRespondWith(truncated);

		worker(20).run(run.getId(), this.source, List.of(term("java"), term("backend")));

		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		// Both searches read only new jobs (the second one the one the first one saved)
		assertThat(finished.isOverflow()).isTrue();
		assertThat(finished.getMessage()).contains("Overflow in 2 search(es)");
	}

	@Test
	void filtersThatTheSourceUnderstandsAsTheSameRequestShareOneSearch() {
		// I5: the source ignores the level, so the two filters are one download
		this.source.normalizeWith((filter) -> new JobFilter(null, null, null, null, filter.searchTerm()));
		SyncRun run = newRun();
		List<JobFilter> filters = List.of(new JobFilter(Set.of(Level.JUNIOR), null, null, null, "java"),
				new JobFilter(Set.of(Level.SENIOR), null, null, null, "java"));

		worker(20).run(run.getId(), this.source, filters);

		assertThat(this.source.calls()).containsExactly(new JobFilter(null, null, null, null, "java"));
		assertThat(this.searchRepository.findAll()).extracting(Search::getQueryKey)
			.containsExactly("MEU_PADRINHO|levels=|areas=|workModes=|contractTypes=|term=java");
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getMessage()).isEqualTo("Searches made: 1.");
	}

	@Test
	void runClosedAsAbandonedWhileWorkingIsNotChangedByTheWorker() {
		SyncRun run = newRun();
		SyncRun abandoned = this.runRepository.findById(run.getId()).orElseThrow();
		abandoned.fail(LocalDateTime.now(), "Abandoned: closed by a newer sync");
		this.runRepository.save(abandoned);

		worker(20).run(run.getId(), this.source, List.of(term("java")));

		SyncRun after = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(after.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(after.getMessage()).isEqualTo("Abandoned: closed by a newer sync");
	}

	private SyncWorker worker(int maxSearches) {
		return new SyncWorker(this.runRepository, this.searchRepository, this.jobRepository, this.writer, this.linker,
				this.titlePass, this.enricher,
				new SyncProperties(maxSearches, Duration.ofMinutes(30), 30, 50, new SyncProperties.Verify(14),
						new SyncProperties.Schedule(false, "0 0 7 * * *", ""),
						new SyncProperties.AiEnrichment(false, 30, 7)),
				this.clock);
	}

	private SyncRun newRun() {
		return this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now(this.clock)));
	}

	private static JobFilter term(String term) {
		return new JobFilter(Set.of(Level.JUNIOR), null, null, null, term);
	}

}
