package br.com.searchjob.sync.service;

import br.com.searchjob.ai.service.JobTechnologyEnricher;
import org.springframework.jdbc.core.JdbcTemplate;
import br.com.searchjob.support.TestTables;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.sync.FakeJobSource;
import br.com.searchjob.sync.JobDetails;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.JobSourceRateLimitedException;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.SyncTestConfiguration;
import br.com.searchjob.sync.apibr.ApiBrTitlePass;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SearchRepository;
import br.com.searchjob.sync.repository.SyncRunRepository;
import br.com.searchjob.technology.model.Technology;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Details and technologies of the new jobs (issue #49): the worker with a fake source
 * that has details. No network.
 */
@SpringBootTest
@Import(SyncTestConfiguration.class)
class SyncDetailsTests {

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
	void detailAndTechnologiesAreSavedOnTheJob() {
		save("A1", null, LocalDateTime.of(2026, 12, 10, 8, 0));
		this.source.respondToDetailsWith((job) -> Optional.of(new JobDetails("Full text", "https://x.example/a1",
				"Santa Luzia", "MG", ContractType.CLT, List.of("Java", "SQL"))));
		SyncRun run = newRun();

		worker(30).run(run.getId(), this.source, List.of());

		Job a1 = find("A1");
		assertThat(a1.getDescription()).isEqualTo("Full text");
		assertThat(a1.getUrl()).isEqualTo("https://x.example/a1");
		assertThat(a1.getCity()).isEqualTo("Santa Luzia");
		assertThat(a1.getState()).isEqualTo("MG");
		assertThat(a1.getContractType()).isEqualTo(ContractType.CLT);
		assertThat(this.technologyRepository.findAll()).extracting(Technology::getName)
			.containsExactlyInAnyOrder("Java", "SQL");
		assertThat(this.jobTechnologyRepository.findByJobId(a1.getId())).hasSize(2);
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getMessage()).isEqualTo("No profile to search. Details fetched: 1.");
	}

	@Test
	void salaryAndPublicationDateOfTheListAreNeverTouched() {
		LocalDateTime published = LocalDateTime.of(2026, 12, 10, 8, 0);
		save("A1", null, published);
		this.source
			.respondToDetailsWith((job) -> Optional.of(new JobDetails("Text", null, null, null, null, List.of())));

		worker(30).run(newRun().getId(), this.source, List.of());

		Job a1 = find("A1");
		assertThat(a1.getSalaryMin()).isNull();
		assertThat(a1.getSalaryMax()).isNull();
		assertThat(a1.getPublishedAt()).isEqualTo(published);
	}

	@Test
	void fieldsTheListAlreadyGaveAreNotOverwrittenAndMissingOnesStayEmpty() {
		this.jobRepository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("A1")
			.title("Title")
			.url("https://list.example/keep")
			.city("Recife")
			.state("PE")
			.contractType(ContractType.PJ)
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 0, 0))
			.build());
		this.source.respondToDetailsWith(
				(job) -> Optional.of(new JobDetails("Text", null, "Santa Luzia", "MG", ContractType.CLT, List.of())));

		worker(30).run(newRun().getId(), this.source, List.of());

		Job a1 = find("A1");
		assertThat(a1.getUrl()).isEqualTo("https://list.example/keep");
		assertThat(a1.getCity()).isEqualTo("Recife");
		assertThat(a1.getState()).isEqualTo("PE");
		assertThat(a1.getContractType()).isEqualTo(ContractType.PJ);
	}

	@Test
	void onlyActiveJobsWithoutDescriptionAreAsked() {
		save("NEW", null, LocalDateTime.of(2026, 12, 10, 8, 0));
		save("HAS", "Already has text", LocalDateTime.of(2026, 12, 10, 9, 0));
		this.jobRepository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("CLOSED")
			.title("Closed")
			.active(false)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 0, 0))
			.build());
		this.jobRepository.save(Job.builder()
			.source(Source.HIMALAYAS)
			.externalId("OTHER")
			.title("Other source")
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 0, 0))
			.build());
		this.source
			.respondToDetailsWith((job) -> Optional.of(new JobDetails("Text", null, null, null, null, List.of())));

		worker(30).run(newRun().getId(), this.source, List.of());

		assertThat(this.source.detailCalls()).containsExactly("NEW");
		assertThat(find("HAS").getDescription()).isEqualTo("Already has text");
	}

	@Test
	void jobsSavedByTheSameRunGetTheirDetails() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(FakeJobSource.job("N1", "Java dev")), 1));
		this.source.respondToDetailsWith((job) -> Optional
			.of(new JobDetails("Text of " + job.getExternalId(), null, null, null, null, List.of("Java"))));
		SyncRun run = newRun();

		worker(30).run(run.getId(), this.source, List.of(JobFilter.empty()));

		assertThat(find("N1").getDescription()).isEqualTo("Text of N1");
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getNewCount()).isEqualTo(1);
		assertThat(finished.getMessage()).isEqualTo("Searches made: 1. Details fetched: 1.");
	}

	@Test
	void limitCutsTheDetailsNewestFirstAndTheMessageSaysSo() {
		save("OLD", null, LocalDateTime.of(2026, 12, 1, 8, 0));
		save("MID", null, LocalDateTime.of(2026, 12, 5, 8, 0));
		save("NEW", null, LocalDateTime.of(2026, 12, 10, 8, 0));
		this.source
			.respondToDetailsWith((job) -> Optional.of(new JobDetails("Text", null, null, null, null, List.of())));
		SyncRun run = newRun();

		worker(2).run(run.getId(), this.source, List.of());

		assertThat(this.source.detailCalls()).containsExactly("NEW", "MID");
		assertThat(find("OLD").getDescription()).isNull();
		assertThat(this.runRepository.findById(run.getId()).orElseThrow().getMessage())
			.isEqualTo("No profile to search. Details fetched: 2. Details limit reached (2), "
					+ "the rest waits for the next run.");
	}

	@Test
	void exactlyAtTheLimitIsNotReportedAsReached() {
		save("A1", null, LocalDateTime.of(2026, 12, 1, 8, 0));
		save("A2", null, LocalDateTime.of(2026, 12, 2, 8, 0));
		this.source
			.respondToDetailsWith((job) -> Optional.of(new JobDetails("Text", null, null, null, null, List.of())));
		SyncRun run = newRun();

		worker(2).run(run.getId(), this.source, List.of());

		assertThat(this.runRepository.findById(run.getId()).orElseThrow().getMessage())
			.isEqualTo("No profile to search. Details fetched: 2.");
	}

	@Test
	void aDetailThatFailsIsCountedAndTheOthersStillRun() {
		save("A1", null, LocalDateTime.of(2026, 12, 3, 8, 0));
		save("A2", null, LocalDateTime.of(2026, 12, 2, 8, 0));
		save("A3", null, LocalDateTime.of(2026, 12, 1, 8, 0));
		this.source.respondToDetailsWith((job) -> {
			if (job.getExternalId().equals("A2")) {
				throw new JobSourceException("status 500");
			}
			if (job.getExternalId().equals("A3")) {
				throw new IllegalStateException("bug in the source");
			}
			return Optional.of(new JobDetails("Text", null, null, null, null, List.of()));
		});
		SyncRun run = newRun();

		worker(30).run(run.getId(), this.source, List.of());

		assertThat(this.source.detailCalls()).containsExactly("A1", "A2", "A3");
		assertThat(find("A1").getDescription()).isEqualTo("Text");
		assertThat(find("A2").getDescription()).isNull();
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getMessage()).isEqualTo("No profile to search. Details fetched: 1. Details failed: 2.");
	}

	@Test
	void aRateLimitThatDidNotGoAwayStopsTheDetailsButNotTheRun() {
		save("A1", null, LocalDateTime.of(2026, 12, 3, 8, 0));
		save("A2", null, LocalDateTime.of(2026, 12, 2, 8, 0));
		save("A3", null, LocalDateTime.of(2026, 12, 1, 8, 0));
		this.source.respondToDetailsWith((job) -> {
			if (job.getExternalId().equals("A2")) {
				throw new JobSourceRateLimitedException("rate limited, retry after 600 s");
			}
			return Optional.of(new JobDetails("Text", null, null, null, null, List.of()));
		});
		SyncRun run = newRun();

		worker(30).run(run.getId(), this.source, List.of());

		assertThat(this.source.detailCalls()).containsExactly("A1", "A2");
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getMessage()).isEqualTo(
				"No profile to search. Details fetched: 1. Details failed: 1. Details stopped: the source is rate limiting.");
	}

	@Test
	void aJobWithNoDetailsFromTheSourceIsLeftAsItWasAndNotCounted() {
		save("A1", null, LocalDateTime.of(2026, 12, 3, 8, 0));
		this.source.respondToDetailsWith((job) -> Optional.empty());
		SyncRun run = newRun();

		worker(30).run(run.getId(), this.source, List.of());

		assertThat(find("A1").getDescription()).isNull();
		assertThat(this.runRepository.findById(run.getId()).orElseThrow().getMessage())
			.isEqualTo("No profile to search.");
	}

	@Test
	void aDetailWithoutTextSavesAnEmptyDescriptionSoItIsNotAskedAgain() {
		save("A1", null, LocalDateTime.of(2026, 12, 3, 8, 0));
		this.source.respondToDetailsWith((job) -> Optional.of(new JobDetails(null, null, null, null, null, List.of())));

		worker(30).run(newRun().getId(), this.source, List.of());
		worker(30).run(newRun().getId(), this.source, List.of());

		assertThat(find("A1").getDescription()).isEmpty();
		assertThat(this.source.detailCalls()).containsExactly("A1");
	}

	@Test
	void technologiesAreNotDuplicatedAcrossJobsOrRuns() {
		this.technologyRepository.save(new Technology("java"));
		save("A1", null, LocalDateTime.of(2026, 12, 3, 8, 0));
		save("A2", null, LocalDateTime.of(2026, 12, 2, 8, 0));
		this.source.respondToDetailsWith((job) -> Optional
			.of(new JobDetails("Text", null, null, null, null, List.of("Java", "JAVA", "Spring"))));

		worker(30).run(newRun().getId(), this.source, List.of());

		assertThat(this.technologyRepository.findAll()).extracting(Technology::getName)
			.containsExactlyInAnyOrder("java", "Spring");
		assertThat(this.jobTechnologyRepository.count()).isEqualTo(4);
	}

	@Test
	void detailsAreFetchedWithNoTransactionOpen() {
		save("A1", null, LocalDateTime.of(2026, 12, 3, 8, 0));
		this.source
			.respondToDetailsWith((job) -> Optional.of(new JobDetails("Text", null, null, null, null, List.of())));

		worker(30).run(newRun().getId(), this.source, List.of());

		assertThat(this.source.transactionOpenDuringDetailCalls()).containsExactly(false);
	}

	@Test
	void aSourceWithoutDetailsIsNeverAskedAndTheMessageDoesNotMentionThem() {
		save("A1", null, LocalDateTime.of(2026, 12, 3, 8, 0));
		SyncRun run = newRun();

		worker(30).run(run.getId(), this.source, List.of());

		assertThat(this.source.detailCalls()).isEmpty();
		assertThat(this.runRepository.findById(run.getId()).orElseThrow().getMessage())
			.isEqualTo("No profile to search.");
	}

	@Test
	void whenTheSearchFailsTheDetailsAreNotFetched() {
		save("A1", null, LocalDateTime.of(2026, 12, 3, 8, 0));
		this.source
			.respondToDetailsWith((job) -> Optional.of(new JobDetails("Text", null, null, null, null, List.of())));
		this.source.respondWith((filter) -> {
			throw new JobSourceException("down");
		});
		SyncRun run = newRun();

		worker(30).run(run.getId(), this.source, List.of(JobFilter.empty()));

		assertThat(this.source.detailCalls()).isEmpty();
		assertThat(this.runRepository.findById(run.getId()).orElseThrow().getStatus()).isEqualTo(SyncStatus.FAILED);
	}

	private Job save(String externalId, String description, LocalDateTime publishedAt) {
		return this.jobRepository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Title " + externalId)
			.description(description)
			.publishedAt(publishedAt)
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 0, 0))
			.build());
	}

	private Job find(String externalId) {
		return this.jobRepository.findBySourceAndExternalId(Source.MEU_PADRINHO, externalId).orElseThrow();
	}

	private SyncWorker worker(int maxDetails) {
		return new SyncWorker(this.runRepository, this.searchRepository, this.jobRepository, this.writer, this.linker,
				this.titlePass, this.enricher,
				new SyncProperties(20, Duration.ofMinutes(30), maxDetails, 50, new SyncProperties.Verify(14),
						new SyncProperties.Schedule(false, "0 0 7 * * *", ""),
						new SyncProperties.AiEnrichment(false, 30, 7)),
				this.clock);
	}

	private SyncRun newRun() {
		return this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now(this.clock)));
	}

}
