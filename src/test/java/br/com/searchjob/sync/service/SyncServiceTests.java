package br.com.searchjob.sync.service;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.sync.FakeJobSource;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.ManualSyncExecutor;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.SyncTestConfiguration;
import br.com.searchjob.sync.dto.SyncStartResponse;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SearchRepository;
import br.com.searchjob.sync.repository.SyncRunRepository;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The lock of "one sync at a time", the real start time of a run, the closing of runs
 * that a restart cut short, and runs that must never stay RUNNING for good. The sources
 * are fake and the executor only runs the work when the test says so.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
@Import(SyncTestConfiguration.class)
class SyncServiceTests {

	@Autowired
	private SyncService service;

	@Autowired
	private FakeJobSource source;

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
	private ProfileRepository profileRepository;

	@Autowired
	private ProfileTechnologyRepository profileTechnologyRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private SyncFilterBuilder filterBuilder;

	@Autowired
	private SyncWorker worker;

	@Autowired
	private OpenJobVerifier verifier;

	@Autowired
	private SyncProperties properties;

	@Autowired
	private Clock clock;

	@Autowired
	private ConfigurableApplicationContext context;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.source.reset();
		this.executor.discard();
		long userId = this.userRepository.save(new User("Davi")).getId();
		this.profileRepository
			.save(new Profile(userId, "Backend", Level.JUNIOR, Area.BACKEND, WorkMode.REMOTE, null, null, null, null));
	}

	// O banco em memória é compartilhado entre as classes de teste: filhos antes dos pais
	@AfterEach
	void cleanTables() {
		this.executor.discard();
		this.runRepository.deleteAll();
		this.searchRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.profileTechnologyRepository.deleteAll();
		this.profileRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	// ---- I2: a run waiting in the queue is not abandoned

	@Test
	void runWaitingInTheQueueForMoreThanTheAbandonedLimitIsNotClosedAndStillBlocks() {
		long queued = this.service.start(null).runs().get(0).id();
		// It has been waiting longer than sync.abandoned-after (30 minutes)
		SyncRun run = this.runRepository.findById(queued).orElseThrow();
		run.markStarted(LocalDateTime.now(this.clock).minus(this.properties.abandonedAfter()).minusMinutes(10));
		this.runRepository.save(run);

		assertThatThrownBy(() -> this.service.start(null)).isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("A sync is already running");

		assertThat(this.runRepository.findById(queued).orElseThrow().getStatus()).isEqualTo(SyncStatus.RUNNING);
		assertThat(this.runRepository.count()).isEqualTo(1);
		assertThat(this.executor.pending()).isEqualTo(1);
	}

	@Test
	void theOpenJobCheckIsAlsoBlockedByARunThatIsWaitingInTheQueue() {
		this.source.respondToOpenCheckWith((job) -> java.util.Optional.of(true));
		this.service.start(null);

		assertThatThrownBy(() -> this.service.startVerification(null)).isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("A sync is already running");
	}

	@Test
	void canStartAgainOnceTheQueueIsEmpty() {
		this.service.start(null);
		this.executor.drain();

		SyncStartResponse second = this.service.start(null);

		assertThat(second.runs()).hasSize(1);
	}

	@Test
	void runningRowWithNothingInTheQueueStillBlocksWhileYoungAndIsClosedWhenOld() {
		// Rows the memory knows nothing about: left by another copy of the app, for
		// example
		SyncRun young = this.runRepository
			.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now(this.clock).minusMinutes(5)));

		assertThatThrownBy(() -> this.service.start(null)).isInstanceOf(ResponseStatusException.class);

		SyncRun stored = this.runRepository.findById(young.getId()).orElseThrow();
		stored.markStarted(LocalDateTime.now(this.clock).minusMinutes(45));
		this.runRepository.save(stored);

		this.service.start(null);

		SyncRun closed = this.runRepository.findById(young.getId()).orElseThrow();
		assertThat(closed.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(closed.getMessage()).startsWith("Abandoned");
	}

	// ---- I2: the start time is the one of the work, not of the request

	@Test
	void startedAtMovesToTheMomentTheWorkReallyBegins() {
		long runId = this.service.start(null).runs().get(0).id();
		LocalDateTime asked = LocalDateTime.now(this.clock).minusMinutes(20);
		SyncRun run = this.runRepository.findById(runId).orElseThrow();
		run.markStarted(asked);
		this.runRepository.save(run);

		this.executor.drain();

		SyncRun finished = this.runRepository.findById(runId).orElseThrow();
		assertThat(finished.getStartedAt()).isAfter(asked.plusMinutes(10));
		assertThat(finished.getStartedAt()).isBeforeOrEqualTo(finished.getFinishedAt());
	}

	// ---- I3: a restart closes what it cut short

	@Test
	void whenTheAppIsReadyEveryRunStillRunningIsClosedAsInterruptedByTheRestart() {
		SyncRun young = this.runRepository
			.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now(this.clock).minusMinutes(1)));
		SyncRun finished = new SyncRun(Source.API_BR, LocalDateTime.now(this.clock).minusHours(1));
		finished.succeed(LocalDateTime.now(this.clock).minusMinutes(50), 0, 0, 0, 0, false, "done");
		finished = this.runRepository.save(finished);

		this.context.publishEvent(
				new ApplicationReadyEvent(new SpringApplication(), new String[0], this.context, Duration.ZERO));

		SyncRun closed = this.runRepository.findById(young.getId()).orElseThrow();
		assertThat(closed.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(closed.getMessage()).startsWith("Interrupted").contains("restarted");
		assertThat(closed.getFinishedAt()).isNotNull();
		// What had finished is left alone
		SyncRun untouched = this.runRepository.findById(finished.getId()).orElseThrow();
		assertThat(untouched.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(untouched.getMessage()).isEqualTo("done");
		// And the next sync is not blocked by the leftover
		assertThat(this.service.start(null).runs()).hasSize(1);
	}

	// ---- D3: a run never stays RUNNING for good

	@Test
	void executorThatRefusesTheWorkClosesTheRunsAsFailedAndTheAnswerIs500() {
		this.executor.rejectNewWork();

		assertThatThrownBy(() -> this.service.start(null)).isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("500");

		SyncRun run = this.runRepository.findAll().get(0);
		assertThat(run.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(run.getMessage()).isEqualTo("Could not be queued (see the application log)");
		this.executor.discard();
		assertThat(this.service.start(null).runs()).hasSize(1);
	}

	@Test
	void workThatLetsAnExceptionOutClosesTheRunAsFailedWithAFixedMessage() {
		SyncWorker broken = Mockito.mock(SyncWorker.class);
		Mockito.doThrow(new IllegalStateException("secret detail of the database"))
			.when(broken)
			.run(Mockito.anyLong(), Mockito.any(), Mockito.anyList(), Mockito.anyBoolean());
		SyncService service = new SyncService(List.<JobSource>of(this.source), this.runRepository, this.filterBuilder,
				broken, this.verifier, this.executor, this.properties, this.clock);

		long runId = service.start(null).runs().get(0).id();
		this.executor.drain();

		SyncRun run = this.runRepository.findById(runId).orElseThrow();
		assertThat(run.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(run.getMessage()).isEqualTo("Unexpected error while running (see the application log)");
		assertThat(this.executor.busy()).isFalse();
	}

	// ---- D9: one source fails and the other one finishes

	@Test
	void whenOneSourceFailsTheOtherOneStillEndsSucceeded() {
		FakeJobSource failing = new FakeJobSource(Source.MEU_PADRINHO);
		failing.respondWith((filter) -> {
			throw new JobSourceException("answered with status 500");
		});
		FakeJobSource working = new FakeJobSource(Source.HIMALAYAS);
		Job himalayasJob = Job.builder()
			.source(Source.HIMALAYAS)
			.externalId("H1")
			.title("Remote Java dev")
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 12, 0))
			.build();
		working.alwaysRespondWith(new JobSearchResult(List.of(himalayasJob), 1, Map.of(), false, List.of()));
		SyncService both = new SyncService(List.<JobSource>of(failing, working), this.runRepository, this.filterBuilder,
				this.worker, this.verifier, this.executor, this.properties, this.clock);

		SyncStartResponse response = both.start(null);
		this.executor.drain();

		assertThat(response.runs()).hasSize(2);
		for (var started : response.runs()) {
			SyncRun run = this.runRepository.findById(started.id()).orElseThrow();
			if (run.getSource() == Source.MEU_PADRINHO) {
				assertThat(run.getStatus()).isEqualTo(SyncStatus.FAILED);
				assertThat(run.getMessage()).startsWith("Source failed: answered with status 500");
			}
			else {
				assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
				assertThat(run.getNewCount()).isEqualTo(1);
			}
		}
		assertThat(this.jobRepository.findBySourceAndExternalId(Source.HIMALAYAS, "H1")).isPresent();
	}

}
