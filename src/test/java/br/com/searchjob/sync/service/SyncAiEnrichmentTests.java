package br.com.searchjob.sync.service;

import br.com.searchjob.ai.AiTestConfiguration;
import br.com.searchjob.ai.FakeAiClient;
import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiProperties;
import br.com.searchjob.ai.service.AiGateway;
import br.com.searchjob.ai.service.JobTechnologyEnricher;
import br.com.searchjob.job.enums.EnrichmentMethod;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobEnrichment;
import br.com.searchjob.job.repository.JobEnrichmentRepository;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.repository.ProfileJobSearch;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.sync.FakeJobSource;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.ManualSyncExecutor;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.SyncTestConfiguration;
import br.com.searchjob.sync.apibr.ApiBrTitlePass;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SearchRepository;
import br.com.searchjob.sync.repository.SyncRunRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The last step of the sync, the AI reading the technologies of the jobs that still have
 * none (issue #72): when it runs, what the message of the run says, and that it never
 * breaks the sync. The source and the model are fake; made-up texts; no network.
 */
@SpringBootTest(properties = { "ai.enabled=true", "ai.api-key=test-key-123", "ai.max-requests-per-day=100000" })
@Import({ SyncTestConfiguration.class, AiTestConfiguration.class })
class SyncAiEnrichmentTests {

	private static final String JAVA_ONLY = "{\"technologies\": [\"Java\"]}";

	@Autowired
	private FakeJobSource source;

	@Autowired
	private FakeAiClient fakeAi;

	@Autowired
	private ManualSyncExecutor executor;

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
	private ProfileRepository profileRepository;

	@Autowired
	private ProfileTechnologyRepository profileTechnologyRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private ProfileJobSearch profileJobSearch;

	@Autowired
	private SyncJobWriter writer;

	@Autowired
	private DescriptionTechnologyLinker linker;

	@Autowired
	private ApiBrTitlePass titlePass;

	@Autowired
	private JobTechnologyEnricher enricher;

	@Autowired
	private SyncFilterBuilder filterBuilder;

	@Autowired
	private OpenJobVerifier verifier;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private SyncProperties contextProperties;

	@Autowired
	private Clock clock;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.source.reset();
		this.fakeAi.reset();
		this.executor.discard();
		for (String name : List.of("Java", "Docker", "Git")) {
			this.technologyRepository.save(new Technology(name));
		}
		long userId = this.userRepository.save(new User("Davi")).getId();
		this.profileRepository.save(new Profile(userId, "Backend", Level.JUNIOR, null, null, null, null, null, null));
	}

	@AfterEach
	void cleanTables() {
		this.executor.discard();
		this.runRepository.deleteAll();
		this.searchRepository.deleteAll();
		this.enrichmentRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.profileTechnologyRepository.deleteAll();
		this.profileRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	@Test
	void aJobWhoseTextNamesNothingKnownGetsItsTechnologiesFromTheAi() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(newJob("A1", "Experiencia com Springboot", 1)), 1));
		this.fakeAi.reply(JAVA_ONLY);

		SyncRun run = run(worker(true, 30));

		// The text pass came first and found nothing (it marked the job), then the AI
		assertThat(linkedNames("A1")).containsExactly("Java");
		assertThat(this.enrichmentRepository.findByJobId(find("A1").getId())).extracting(JobEnrichment::getMethod)
			.containsExactlyInAnyOrder(EnrichmentMethod.TEXT, EnrichmentMethod.AI);
		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.getMessage()).isEqualTo("Searches made: 1. Technologies read by the AI: 1 job(s).");
		// no transaction was open while the model was called
		assertThat(this.fakeAi.transactionOpenDuringCalls()).containsExactly(false);
	}

	@Test
	void aJobThatTheTextPassAlreadyLinkedIsNotSentToTheAi() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(newJob("A1", "Vaga Java com Docker", 1)), 1));

		SyncRun run = run(worker(true, 30));

		assertThat(this.fakeAi.requests()).isEmpty();
		assertThat(run.getMessage()).isEqualTo("Searches made: 1. Technologies read from descriptions: 1 job(s).");
	}

	@Test
	void withTheStepOffTheAiIsNotAskedAndTheMessageStaysAsItWas() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(newJob("A1", "Experiencia com Springboot", 1)), 1));

		SyncRun run = run(worker(false, 30));

		assertThat(this.fakeAi.requests()).isEmpty();
		assertThat(linkedNames("A1")).isEmpty();
		assertThat(this.enrichmentRepository.findByJobId(find("A1").getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getMethod()).isEqualTo(EnrichmentMethod.TEXT));
		assertThat(run.getMessage()).isEqualTo("Searches made: 1.");
	}

	@Test
	void theSettingsOfTheContextKeepTheStepOffByDefault() {
		assertThat(this.contextProperties.aiEnrichment().enabled()).isFalse();
	}

	@Test
	void theCapPerRunIsTheOneInTheSettings() {
		this.source.alwaysRespondWith(new JobSearchResult(
				List.of(newJob("A1", "Experiencia com Springboot", 1), newJob("A2", "Experiencia com Quarkus", 2)), 2));
		this.fakeAi.reply(JAVA_ONLY);

		SyncRun run = run(worker(true, 1));

		assertThat(this.fakeAi.requests()).hasSize(1);
		assertThat(run.getMessage()).isEqualTo("Searches made: 1. Technologies read by the AI: 1 job(s).");
	}

	@Test
	void withTheAiOffTheRunSucceedsAndTheMessageSaysTheStepStopped() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(newJob("A1", "Experiencia com Springboot", 1)), 1));
		JobTechnologyEnricher off = enricherWith(properties(false, "test-key-123", 100));

		SyncRun run = run(worker(off, true, 30));

		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.getNewCount()).isEqualTo(1);
		assertThat(run.getMessage()).isEqualTo(
				"Searches made: 1. AI technology reading stopped: the AI is off or has no key (ai.enabled and AI_API_KEY).");
		assertThat(this.fakeAi.requests()).isEmpty();
		// Rule: nothing is marked as analysed
		assertThat(this.enrichmentRepository.findByJobId(find("A1").getId())).singleElement()
			.satisfies((mark) -> assertThat(mark.getMethod()).isEqualTo(EnrichmentMethod.TEXT));
	}

	@Test
	void aRefusalMidWayKeepsWhatWasDoneStopsTheRestAndDoesNotBreakTheSync() {
		this.source.alwaysRespondWith(new JobSearchResult(
				List.of(newJob("A1", "Experiencia com Springboot", 1), newJob("A2", "Experiencia com Quarkus", 2)), 2));
		// the newest job is read first: A1 is the newer one (1 hour ago, A2 2 hours)
		this.fakeAi.reply(JAVA_ONLY);
		this.fakeAi.fail(AiException.providerRateLimited());

		SyncRun run = run(worker(true, 30));

		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.getMessage()).isEqualTo("Searches made: 1. Technologies read by the AI: 1 job(s). "
				+ "AI technology reading stopped: the AI limit was reached (daily limit of the app or rate limit of the provider).");
		assertThat(this.enrichmentRepository.findByJobId(find("A2").getId())).extracting(JobEnrichment::getMethod)
			.containsExactly(EnrichmentMethod.TEXT);
	}

	@Test
	void anAnswerThatCannotBeUsedIsCountedAndTheOtherJobsGoOn() {
		this.source.alwaysRespondWith(new JobSearchResult(
				List.of(newJob("A1", "Experiencia com Springboot", 1), newJob("A2", "Experiencia com Quarkus", 2)), 2));
		this.fakeAi.reply("isto nao e JSON");
		this.fakeAi.reply(JAVA_ONLY);

		SyncRun run = run(worker(true, 30));

		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.getMessage()).isEqualTo(
				"Searches made: 1. Technologies read by the AI: 1 job(s). AI answers that could not be used: 1 job(s).");
	}

	@Test
	void anUnexpectedErrorOfTheStepNeverFailsTheRun() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(newJob("A1", "Experiencia com Springboot", 1)), 1));
		JobTechnologyEnricher broken = Mockito.mock(JobTechnologyEnricher.class);
		Mockito.when(broken.enrich(Mockito.anyInt(), Mockito.anyInt()))
			.thenThrow(new IllegalStateException("secret detail of the database"));

		SyncRun run = run(worker(broken, true, 30));

		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.getNewCount()).isEqualTo(1);
		assertThat(run.getMessage()).isEqualTo(
				"Searches made: 1. AI technology reading stopped: an unexpected error (see the application log).");
		assertThat(run.getMessage()).doesNotContain("secret");
	}

	@Test
	void theStepReadsTheSavedJobsEvenWhenTheSourceFailed() {
		long id = this.jobRepository
			.save(savedJob("OLD1", "Experiencia com Springboot", LocalDateTime.now(this.clock).minusDays(1)))
			.getId();
		// an earlier run already did the text pass (this one fails before it)
		this.enrichmentRepository.save(new JobEnrichment(id, EnrichmentMethod.TEXT, 0, LocalDateTime.now(this.clock)));
		this.source.respondWith((filter) -> {
			throw new JobSourceException("the source is down");
		});
		this.fakeAi.reply(JAVA_ONLY);

		SyncRun run = run(worker(true, 30));

		assertThat(run.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(run.getMessage()).contains("Source failed: the source is down")
			.contains("Technologies read by the AI: 1 job(s)");
		assertThat(this.jobTechnologyRepository.findByJobId(id)).hasSize(1);
	}

	@Test
	void theRunWithoutTheFlagDoesNotDoTheAiStepAndThatIsTheDefault() {
		this.source.alwaysRespondWith(new JobSearchResult(List.of(newJob("A1", "Experiencia com Springboot", 1)), 1));
		SyncWorker worker = worker(true, 30);
		SyncRun created = this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now(this.clock)));

		// the run of three arguments is the one without the AI step
		worker.run(created.getId(), this.source, List.of(JobFilter.empty()));

		assertThat(this.fakeAi.requests()).isEmpty();
		assertThat(this.runRepository.findById(created.getId()).orElseThrow().getMessage())
			.isEqualTo("Searches made: 1.");
	}

	@Test
	void anExecutionWithTwoSourcesDoesTheAiStepOnlyOnceInTheLastRunAndTheCapIsOfTheExecution() {
		for (int i = 1; i <= 3; i++) {
			this.jobRepository
				.save(savedJob("S" + i, "Experiencia com Springboot " + i, LocalDateTime.now(this.clock).minusDays(i)));
		}
		FakeJobSource second = new FakeJobSource(Source.HIMALAYAS);
		SyncService service = new SyncService(List.of(this.source, second), this.runRepository, this.filterBuilder,
				worker(true, 2), this.verifier, this.executor, this.contextProperties, this.clock);
		this.fakeAi.reply(JAVA_ONLY);
		this.fakeAi.reply(JAVA_ONLY);

		service.start(null);
		this.executor.drain();

		// Rule: the limit (2) is of the whole execution, not of each source
		assertThat(this.fakeAi.requests()).hasSize(2);
		List<SyncRun> runs = this.runRepository.findAll()
			.stream()
			.sorted(Comparator.comparing(SyncRun::getId))
			.toList();
		assertThat(runs).hasSize(2);
		assertThat(runs.get(0).getMessage()).doesNotContain("AI");
		assertThat(runs.get(1).getMessage()).contains("Technologies read by the AI: 2 job(s)");
	}

	// ---- helpers

	private SyncRun run(SyncWorker worker) {
		SyncRun created = this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now(this.clock)));
		worker.run(created.getId(), this.source, List.of(JobFilter.empty()), true);
		return this.runRepository.findById(created.getId()).orElseThrow();
	}

	private SyncWorker worker(boolean aiStep, int maxPerRun) {
		return worker(this.enricher, aiStep, maxPerRun);
	}

	private SyncWorker worker(JobTechnologyEnricher enricherToUse, boolean aiStep, int maxPerRun) {
		return new SyncWorker(this.runRepository, this.searchRepository, this.jobRepository, this.writer, this.linker,
				this.titlePass, enricherToUse,
				new SyncProperties(20, Duration.ofMinutes(30), 30, 50, new SyncProperties.Verify(14),
						new SyncProperties.Schedule(false, "0 0 7 * * *", ""),
						new SyncProperties.AiEnrichment(aiStep, maxPerRun, 7)),
				this.clock);
	}

	private static AiProperties properties(boolean enabled, String key, int maxRequestsPerDay) {
		return new AiProperties(enabled, "https://example.invalid/v1", "test-model", key, maxRequestsPerDay,
				Duration.ofSeconds(5), 12_000, 4_000, 20, Duration.ofSeconds(1));
	}

	private JobTechnologyEnricher enricherWith(AiProperties properties) {
		AiGateway gateway = new AiGateway(properties, this.fakeAi, this.clock);
		return new JobTechnologyEnricher(this.jobRepository, this.jobTechnologyRepository, this.enrichmentRepository,
				this.technologyRepository, this.profileRepository, this.profileJobSearch, gateway, this.jsonMapper,
				this.transactions, this.clock);
	}

	/** A job as the source returns it, published this many hours ago. */
	private Job newJob(String externalId, String description, int hoursAgo) {
		return savedJob(externalId, description, LocalDateTime.now(this.clock).minusHours(hoursAgo));
	}

	private Job savedJob(String externalId, String description, LocalDateTime publishedAt) {
		return Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Title " + externalId)
			.description(description)
			.publishedAt(publishedAt)
			.active(true)
			.syncedAt(LocalDateTime.now(this.clock))
			.build();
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

}
