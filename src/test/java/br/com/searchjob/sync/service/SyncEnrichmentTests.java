package br.com.searchjob.sync.service;

import br.com.searchjob.ai.service.JobTechnologyEnricher;
import br.com.searchjob.job.enums.EnrichmentMethod;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobEnrichment;
import br.com.searchjob.job.repository.JobEnrichmentRepository;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.sync.FakeJobSource;
import br.com.searchjob.sync.JobDetails;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSourceException;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The sync reading the technologies in the descriptions (issue #71): on the new and the
 * known jobs, when the detail arrives, and in the pass over the jobs already saved. The
 * worker with a fake source; made-up texts; no network.
 */
@SpringBootTest
@Import(SyncTestConfiguration.class)
class SyncEnrichmentTests {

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
	private JobEnrichmentRepository enrichmentRepository;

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
	private TransactionTemplate transactions;

	@Autowired
	private Clock clock;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.source.reset();
		for (String name : List.of("Java", "Docker", "Git")) {
			this.technologyRepository.save(new Technology(name));
		}
	}

	@AfterEach
	void cleanTables() {
		this.runRepository.deleteAll();
		this.searchRepository.deleteAll();
		this.enrichmentRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.technologyRepository.deleteAll();
	}

	@Test
	void aNewJobGetsTheTechnologiesItsDescriptionMentions() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(withText("A1", "Vaga Java com Docker")), 1));

		SyncRun run = worker().run(JobFilter.empty());

		assertThat(linkedNames("A1")).containsExactlyInAnyOrder("Java", "Docker");
		assertThat(this.enrichmentRepository.findByJobId(find("A1").getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getMethod()).isEqualTo(EnrichmentMethod.TEXT));
		assertThat(run.getMessage()).isEqualTo("Searches made: 1. Technologies read from descriptions: 1 job(s).");
	}

	@Test
	void aNewJobWhoseSourceBroughtTechnologiesIsNotReadFromTheText() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(withText("A1", "Vaga Java com Docker")), 1,
				Map.of("A1", List.of("Python"))));

		SyncRun run = worker().run(JobFilter.empty());

		assertThat(linkedNames("A1")).containsExactly("Python");
		assertThat(this.enrichmentRepository.count()).isZero();
		assertThat(run.getMessage()).isEqualTo("Searches made: 1.");
	}

	@Test
	void aKnownJobWithoutTechnologiesIsReadWhenTheSourceReturnsItAndOnlyOnce() {
		saveJob("A1", "Vaga Java", true);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(withText("A1", "Vaga Java")), 1));

		SyncRun first = worker().run(JobFilter.empty());
		SyncRun second = worker().run(JobFilter.empty());

		assertThat(linkedNames("A1")).containsExactly("Java");
		assertThat(first.getMessage()).isEqualTo("Searches made: 1. Technologies read from descriptions: 1 job(s).");
		assertThat(second.getMessage()).isEqualTo("Searches made: 1.");
		assertThat(this.enrichmentRepository.count()).isEqualTo(1);
	}

	@Test
	void aJobAlreadyMarkedIsNotReadAgain() {
		Job job = saveJob("A1", "Vaga Java", true);
		this.enrichmentRepository.save(new JobEnrichment(job.getId(), EnrichmentMethod.TEXT, 0, now()));
		this.source.alwaysRespondWith(new JobSearchResult(List.of(withText("A1", "Vaga Java")), 1));

		SyncRun run = worker().run(JobFilter.empty());

		assertThat(linkedNames("A1")).isEmpty();
		assertThat(run.getMessage()).isEqualTo("Searches made: 1.");
	}

	@Test
	void aJobThatTheSyncJustClosedIsNotReadByTheHookNorByThePass() {
		saveJob("A1", "Vaga Java", true);
		Job closed = Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("A1")
			.title("Title A1")
			.description("Vaga Java")
			.active(false)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 12, 0))
			.build();
		this.source.alwaysRespondWith(new JobSearchResult(List.of(closed), 1));

		SyncRun run = worker().run(JobFilter.empty());

		assertThat(find("A1").isActive()).isFalse();
		assertThat(linkedNames("A1")).isEmpty();
		assertThat(this.enrichmentRepository.count()).isZero();
		assertThat(run.getMessage()).isEqualTo("Searches made: 1.");
	}

	@Test
	void theDescriptionThatComesWithTheDetailIsRead() {
		saveJob("A1", null, true);
		this.source.respondToDetailsWith(
				(job) -> Optional.of(new JobDetails("<p>Java e Docker</p>", null, null, null, null, List.of())));

		SyncRun run = worker().run();

		assertThat(linkedNames("A1")).containsExactlyInAnyOrder("Java", "Docker");
		assertThat(run.getMessage())
			.isEqualTo("No profile to search. Details fetched: 1. Technologies read from descriptions: 1 job(s).");
	}

	@Test
	void technologiesOfTheDetailWinOverTheText() {
		saveJob("A1", null, true);
		this.source.respondToDetailsWith(
				(job) -> Optional.of(new JobDetails("Java e Docker", null, null, null, null, List.of("Kotlin"))));

		SyncRun run = worker().run();

		assertThat(linkedNames("A1")).containsExactly("Kotlin");
		assertThat(this.enrichmentRepository.count()).isZero();
		assertThat(run.getMessage()).isEqualTo("No profile to search. Details fetched: 1.");
	}

	@Test
	void theDetailReadsAgainAJobThatHadAMarkAndUpdatesTheMark() {
		Job job = saveJob("A1", null, true);
		this.enrichmentRepository.save(new JobEnrichment(job.getId(), EnrichmentMethod.TEXT, 0, now()));
		this.source
			.respondToDetailsWith((details) -> Optional.of(new JobDetails("Java", null, null, null, null, List.of())));

		worker().run();

		assertThat(linkedNames("A1")).containsExactly("Java");
		assertThat(this.enrichmentRepository.findByJobId(job.getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getTechnologiesFound()).isEqualTo(1));
	}

	@Test
	void theEndOfTheRunReadsTheJobsAlreadySavedAndTheNextRunFindsNothingToDo() {
		saveJob("A1", "Java e Git", true);
		saveJob("A2", "Sem tecnologia aqui", true);
		saveJob("A3", "Docker", true);
		saveJob("A4", "Java", false);

		SyncRun first = worker().run();
		SyncRun second = worker().run();

		assertThat(first.getMessage())
			.isEqualTo("No profile to search. Technologies read from descriptions: 2 job(s).");
		assertThat(second.getMessage()).isEqualTo("No profile to search.");
		assertThat(linkedNames("A1")).containsExactlyInAnyOrder("Java", "Git");
		assertThat(linkedNames("A2")).isEmpty();
		assertThat(linkedNames("A3")).containsExactly("Docker");
		assertThat(linkedNames("A4")).isEmpty();
		// A1, A2 and A3 were read (A2 with nothing found); A4 is closed
		assertThat(this.enrichmentRepository.count()).isEqualTo(3);
	}

	@Test
	void theEndOfTheRunDoesNotCreateTechnologies() {
		saveJob("A1", "Experiência com Elixir e Erlang", true);

		worker().run();

		assertThat(this.technologyRepository.count()).isEqualTo(3);
	}

	@Test
	void theEndOfTheRunPassDoesNotRunWhenTheSourceFails() {
		saveJob("A1", "Java", true);
		this.source.respondWith((filter) -> {
			throw new JobSourceException("down");
		});

		SyncRun run = worker().run(JobFilter.empty());

		assertThat(run.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(this.enrichmentRepository.count()).isZero();
	}

	@Test
	void aFailureReadingADescriptionDoesNotBreakTheSync() {
		JobEnrichmentRepository failing = mock(JobEnrichmentRepository.class);
		when(failing.save(any(JobEnrichment.class))).thenThrow(new IllegalStateException("boom"));
		DescriptionTechnologyLinker broken = new DescriptionTechnologyLinker(this.jobRepository,
				this.technologyRepository, this.jobTechnologyRepository, failing, this.transactions, this.clock);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(withText("A1", "Vaga Java")), 1));
		saveJob("OLD", "Docker", true);

		SyncRun run = worker(broken).run(JobFilter.empty());

		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.getNewCount()).isEqualTo(1);
		assertThat(run.getMessage()).isEqualTo("Searches made: 1.");
		assertThat(find("A1")).isNotNull();
		assertThat(linkedNames("A1")).isEmpty();
		assertThat(linkedNames("OLD")).isEmpty();
	}

	private static LocalDateTime now() {
		return LocalDateTime.of(2026, 12, 15, 10, 0);
	}

	private Job withText(String externalId, String description) {
		return Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Title " + externalId)
			.description(description)
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 12, 0))
			.build();
	}

	private Job saveJob(String externalId, String description, boolean active) {
		return this.jobRepository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Title " + externalId)
			.description(description)
			.publishedAt(LocalDateTime.of(2026, 12, 10, 8, 0))
			.active(active)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 0, 0))
			.build());
	}

	private Job find(String externalId) {
		return this.jobRepository.findBySourceAndExternalId(Source.MEU_PADRINHO, externalId).orElseThrow();
	}

	private List<String> linkedNames(String externalId) {
		return this.jobTechnologyRepository.findByJobId(find(externalId).getId())
			.stream()
			.map((link) -> this.technologyRepository.findById(link.getTechnologyId()).orElseThrow().getName())
			.toList();
	}

	private Runner worker() {
		return worker(this.linker);
	}

	private Runner worker(DescriptionTechnologyLinker linkerToUse) {
		return new Runner(new SyncWorker(this.runRepository, this.searchRepository, this.jobRepository, this.writer,
				linkerToUse, this.titlePass, this.enricher,
				new SyncProperties(20, Duration.ofMinutes(30), 30, 50, new SyncProperties.Verify(14),
						new SyncProperties.Schedule(false, "0 0 7 * * *", ""),
						new SyncProperties.AiEnrichment(false, 30, 7)),
				this.clock));
	}

	/** Runs the worker on a new run and gives the run back as it was saved. */
	private final class Runner {

		private final SyncWorker worker;

		Runner(SyncWorker worker) {
			this.worker = worker;
		}

		SyncRun run(JobFilter... filters) {
			SyncRun run = SyncEnrichmentTests.this.runRepository
				.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now(SyncEnrichmentTests.this.clock)));
			this.worker.run(run.getId(), SyncEnrichmentTests.this.source, List.of(filters));
			return SyncEnrichmentTests.this.runRepository.findById(run.getId()).orElseThrow();
		}

	}

}
