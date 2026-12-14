package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SearchRepository;
import br.com.searchjob.sync.repository.SyncRunRepository;
import br.com.searchjob.sync.service.SyncService;
import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.model.JobApplication;
import br.com.searchjob.jobapplication.repository.JobApplicationRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * The daily schedule (issue #50) with the defaults: it is off, nothing is scheduled, and
 * the work the schedule runs ({@link SyncService#startScheduled()}) never throws.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
@Import(SyncTestConfiguration.class)
class SyncScheduleTests {

	@Autowired
	private ApplicationContext context;

	@Autowired
	private SyncProperties properties;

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
	private JobApplicationRepository applicationRepository;

	@Autowired
	private UserRepository userRepository;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.source.reset();
		this.executor.discard();
	}

	@AfterEach
	void cleanTables() {
		this.runRepository.deleteAll();
		this.searchRepository.deleteAll();
		this.applicationRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	@Test
	void isOffByDefaultAndNothingIsScheduledInTheTestContext() {
		assertThat(this.properties.schedule().enabled()).isFalse();
		assertThat(this.properties.schedule().cron()).isEqualTo("0 0 7 * * *");
		assertThat(this.properties.schedule().zone()).isEmpty();
		assertThat(this.context.getBeansOfType(SyncScheduleConfiguration.class)).isEmpty();
		assertThat(this.context.getBeansOfType(ScheduledTaskHolder.class)).isEmpty();
	}

	@Test
	void scheduledRunDoesTheSyncAndThenQueuesTheOpenJobCheckBehindIt() {
		this.source.respondToOpenCheckWith((job) -> Optional.of(false));
		long userId = this.userRepository.save(new User("Davi")).getId();
		Job job = this.jobRepository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("A1")
			.title("Title A1")
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 1, 1, 0, 0))
			.build());
		this.applicationRepository
			.save(new JobApplication(userId, job.getId(), ApplicationStatus.SAVED, null, LocalDateTime.now()));

		this.service.startScheduled();

		// The sync run is created at once; the check is queued behind it and has no run
		// yet
		assertThat(this.runRepository.count()).isEqualTo(1);
		assertThat(this.executor.pending()).isEqualTo(2);

		this.executor.drain();

		List<SyncRun> runs = this.runRepository.findAll();
		assertThat(runs).hasSize(2).allSatisfy((run) -> assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED));
		assertThat(runs).extracting(SyncRun::getMessage)
			.anyMatch((message) -> message.startsWith("Open-job check"))
			.anyMatch((message) -> message.equals("No profile to search."));
		assertThat(this.jobRepository.findById(job.getId()).orElseThrow().isActive()).isFalse();
	}

	@Test
	void scheduledRunWithoutOpenCheckSupportOnlyDoesTheSync() {
		this.service.startScheduled();

		assertThat(this.executor.pending()).isEqualTo(1);
		this.executor.drain();
		assertThat(this.runRepository.count()).isEqualTo(1);
	}

	@Test
	void doesNotThrowAndOnlyLogsWhenNoSourceIsEnabled() {
		this.source.setEnabled(false);

		assertThatCode(() -> this.service.startScheduled()).doesNotThrowAnyException();

		assertThat(this.runRepository.count()).isZero();
		assertThat(this.executor.pending()).isZero();
	}

	@Test
	void doesNotThrowAndQueuesNothingWhenASyncIsAlreadyRunning() {
		this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now()));

		assertThatCode(() -> this.service.startScheduled()).doesNotThrowAnyException();

		assertThat(this.runRepository.count()).isEqualTo(1);
		assertThat(this.executor.pending()).isZero();
	}

}
