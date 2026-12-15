package br.com.searchjob.sync.service;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.model.JobApplication;
import br.com.searchjob.jobapplication.repository.JobApplicationRepository;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.repository.ProfileJobSearch;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.sync.FakeJobSource;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.JobSourceRateLimitedException;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.SyncTestConfiguration;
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
 * The open-job check (issue #51): which jobs are picked and what happens to each answer.
 * A fake source (no network); SQLite in memory.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
@Import(SyncTestConfiguration.class)
class OpenJobVerifierTests {

	private static final LocalDateTime LONG_AGO = LocalDateTime.of(2026, 1, 1, 0, 0);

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
	private JobApplicationRepository applicationRepository;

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
	private Clock clock;

	private long userId;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.source.reset();
		this.userId = this.userRepository.save(new User("Davi")).getId();
	}

	@AfterEach
	void cleanTables() {
		this.runRepository.deleteAll();
		this.searchRepository.deleteAll();
		this.applicationRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.jobRepository.deleteAll();
		this.profileTechnologyRepository.deleteAll();
		this.profileRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	// ---- what happens to each answer

	@Test
	void closedJobBecomesInactiveAndOpenJobIsConfirmed() {
		Job closed = job("CLOSED", true, null, LONG_AGO);
		Job open = job("OPEN", true, null, LONG_AGO);
		apply(closed, ApplicationStatus.SAVED);
		apply(open, ApplicationStatus.APPLIED);
		this.source.respondToOpenCheckWith((job) -> Optional.of(!job.getExternalId().equals("CLOSED")));
		SyncRun run = newRun();

		verifier(50, 14).run(run.getId(), this.source);

		assertThat(find("CLOSED").isActive()).isFalse();
		assertThat(find("OPEN").isActive()).isTrue();
		// Confirmed open: the sync date moves forward (so it goes last next time)
		assertThat(find("OPEN").getSyncedAt()).isAfter(LONG_AGO);
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getReadCount()).isEqualTo(2);
		assertThat(finished.getUpdatedCount()).isEqualTo(1);
		assertThat(finished.getDeactivatedCount()).isEqualTo(1);
		assertThat(finished.getNewCount()).isZero();
		assertThat(finished.getMessage()).isEqualTo("Open-job check. Checked: 2. Still open: 1. Closed: 1.");
	}

	@Test
	void sourceThatCannotSayLeavesTheJobAsItIsAndIsCounted() {
		apply(job("A1", true, null, LONG_AGO), ApplicationStatus.SAVED);
		this.source.respondToOpenCheckWith((job) -> Optional.empty());
		SyncRun run = newRun();

		verifier(50, 14).run(run.getId(), this.source);

		assertThat(find("A1").isActive()).isTrue();
		assertThat(find("A1").getSyncedAt()).isEqualTo(LONG_AGO);
		assertThat(this.runRepository.findById(run.getId()).orElseThrow().getMessage())
			.isEqualTo("Open-job check. Checked: 1. Still open: 0. Closed: 0. Source could not say: 1.");
	}

	@Test
	void aJobThatFailsIsCountedAndTheCheckGoesOn() {
		apply(job("A1", true, null, LONG_AGO), ApplicationStatus.SAVED);
		apply(job("A2", true, null, LONG_AGO.plusDays(1)), ApplicationStatus.SAVED);
		apply(job("A3", true, null, LONG_AGO.plusDays(2)), ApplicationStatus.SAVED);
		this.source.respondToOpenCheckWith((job) -> {
			if (job.getExternalId().equals("A1")) {
				throw new JobSourceException("status 500");
			}
			if (job.getExternalId().equals("A2")) {
				throw new IllegalStateException("bug in the source");
			}
			return Optional.of(false);
		});
		SyncRun run = newRun();

		verifier(50, 14).run(run.getId(), this.source);

		assertThat(this.source.openCalls()).containsExactly("A1", "A2", "A3");
		assertThat(find("A3").isActive()).isFalse();
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getReadCount()).isEqualTo(3);
		assertThat(finished.getDeactivatedCount()).isEqualTo(1);
		assertThat(finished.getMessage()).isEqualTo("Open-job check. Checked: 1. Still open: 0. Closed: 1. Failed: 2.");
	}

	@Test
	void aRateLimitThatDidNotGoAwayStopsTheCheck() {
		apply(job("A1", true, null, LONG_AGO), ApplicationStatus.SAVED);
		apply(job("A2", true, null, LONG_AGO.plusDays(1)), ApplicationStatus.SAVED);
		this.source.respondToOpenCheckWith((job) -> {
			throw new JobSourceRateLimitedException("rate limited, retry after 600 s");
		});
		SyncRun run = newRun();

		verifier(50, 14).run(run.getId(), this.source);

		assertThat(this.source.openCalls()).containsExactly("A1");
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getMessage()).contains("Failed: 1").contains("Stopped: the source is rate limiting");
	}

	@Test
	void aSourceThatTurnsOffFailsTheRunAndKeepsTheCounters() {
		apply(job("A1", true, null, LONG_AGO), ApplicationStatus.SAVED);
		apply(job("A2", true, null, LONG_AGO.plusDays(1)), ApplicationStatus.SAVED);
		this.source.respondToOpenCheckWith((job) -> {
			if (job.getExternalId().equals("A2")) {
				throw new JobSourceDisabledException("source is disabled");
			}
			return Optional.of(false);
		});
		SyncRun run = newRun();

		verifier(50, 14).run(run.getId(), this.source);

		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(finished.getDeactivatedCount()).isEqualTo(1);
		assertThat(finished.getMessage()).startsWith("Open-job check failed: Source is disabled");
	}

	@Test
	void withNothingOfInterestTheRunSaysSo() {
		job("A1", true, LocalDateTime.now(), LONG_AGO);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));
		SyncRun run = newRun();

		verifier(50, 14).run(run.getId(), this.source);

		assertThat(this.source.openCalls()).isEmpty();
		SyncRun finished = this.runRepository.findById(run.getId()).orElseThrow();
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getMessage()).isEqualTo("Open-job check. No open job of interest to check.");
	}

	// ---- which jobs are picked

	@Test
	void picksJobsWithSavedAppliedOrInterviewApplicationsOfAnyUser() {
		long otherUser = this.userRepository.save(new User("Maria")).getId();
		apply(job("SAVED", true, null, LONG_AGO), ApplicationStatus.SAVED);
		apply(job("APPLIED", true, null, LONG_AGO), ApplicationStatus.APPLIED);
		this.applicationRepository.save(new JobApplication(otherUser, job("INTERVIEW", true, null, LONG_AGO).getId(),
				ApplicationStatus.INTERVIEW, null, LocalDateTime.now()));
		apply(job("REJECTED", true, null, LONG_AGO), ApplicationStatus.REJECTED);
		apply(job("DISCARDED", true, null, LONG_AGO), ApplicationStatus.DISCARDED);
		job("NO_APPLICATION", true, null, LONG_AGO);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));

		verifier(50, 14).run(newRun().getId(), this.source);

		assertThat(this.source.openCalls()).containsExactlyInAnyOrder("SAVED", "APPLIED", "INTERVIEW");
	}

	@Test
	void picksRecentActiveJobsThatMatchSomeProfile() {
		profile(Level.JUNIOR);
		LocalDateTime recent = LocalDateTime.now().minusDays(3);
		job("MATCH", true, recent, LONG_AGO, Level.JUNIOR);
		job("MATCH_NO_LEVEL", true, recent, LONG_AGO, null);
		job("WRONG_LEVEL", true, recent, LONG_AGO, Level.SENIOR);
		job("OLD", true, LocalDateTime.now().minusDays(30), LONG_AGO, Level.JUNIOR);
		job("INACTIVE", false, recent, LONG_AGO, Level.JUNIOR);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));

		verifier(50, 14).run(newRun().getId(), this.source);

		assertThat(this.source.openCalls()).containsExactlyInAnyOrder("MATCH", "MATCH_NO_LEVEL");
	}

	@Test
	void recentDaysSettingMovesTheLine() {
		profile(Level.JUNIOR);
		job("TEN_DAYS", true, LocalDateTime.now().minusDays(10), LONG_AGO, Level.JUNIOR);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));

		verifier(50, 7).run(newRun().getId(), this.source);
		assertThat(this.source.openCalls()).isEmpty();

		verifier(50, 14).run(newRun().getId(), this.source);
		assertThat(this.source.openCalls()).containsExactly("TEN_DAYS");
	}

	@Test
	void aJobWithoutPublicationDateCountsBySyncDate() {
		profile(Level.JUNIOR);
		job("NO_DATE_RECENT", true, null, LocalDateTime.now().minusDays(1), Level.JUNIOR);
		job("NO_DATE_OLD", true, null, LONG_AGO, Level.JUNIOR);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));

		verifier(50, 14).run(newRun().getId(), this.source);

		assertThat(this.source.openCalls()).containsExactly("NO_DATE_RECENT");
	}

	@Test
	void inactiveJobsAndJobsOfOtherSourcesAreNotAsked() {
		apply(job("CLOSED", false, null, LONG_AGO), ApplicationStatus.SAVED);
		Job other = this.jobRepository.save(Job.builder()
			.source(Source.HIMALAYAS)
			.externalId("OTHER")
			.title("Other source")
			.active(true)
			.syncedAt(LONG_AGO)
			.build());
		apply(other, ApplicationStatus.SAVED);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));

		verifier(50, 14).run(newRun().getId(), this.source);

		assertThat(this.source.openCalls()).isEmpty();
	}

	@Test
	void jobsOfApplicationsComeFirstAndEachGroupStartsWithTheLeastRecentlyConfirmed() {
		profile(Level.JUNIOR);
		LocalDateTime recent = LocalDateTime.now().minusDays(1);
		job("RECENT_OLDER_SYNC", true, recent, LONG_AGO, Level.JUNIOR);
		job("RECENT_NEWER_SYNC", true, recent, LONG_AGO.plusDays(5), Level.JUNIOR);
		apply(job("APP_NEWER_SYNC", true, null, LONG_AGO.plusDays(2)), ApplicationStatus.SAVED);
		apply(job("APP_OLDER_SYNC", true, null, LONG_AGO.plusDays(1)), ApplicationStatus.INTERVIEW);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));

		verifier(50, 14).run(newRun().getId(), this.source);

		assertThat(this.source.openCalls()).containsExactly("APP_OLDER_SYNC", "APP_NEWER_SYNC", "RECENT_OLDER_SYNC",
				"RECENT_NEWER_SYNC");
	}

	@Test
	void jobThatIsBothAnApplicationAndRecentIsAskedOnce() {
		profile(Level.JUNIOR);
		apply(job("BOTH", true, LocalDateTime.now().minusDays(1), LONG_AGO, Level.JUNIOR), ApplicationStatus.SAVED);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));

		verifier(50, 14).run(newRun().getId(), this.source);

		assertThat(this.source.openCalls()).containsExactly("BOTH");
	}

	@Test
	void limitCutsTheCheckAndApplicationsHavePriority() {
		profile(Level.JUNIOR);
		apply(job("APP1", true, null, LONG_AGO), ApplicationStatus.SAVED);
		apply(job("APP2", true, null, LONG_AGO.plusDays(1)), ApplicationStatus.SAVED);
		job("RECENT", true, LocalDateTime.now().minusDays(1), LONG_AGO, Level.JUNIOR);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));
		SyncRun run = newRun();

		verifier(2, 14).run(run.getId(), this.source);

		assertThat(this.source.openCalls()).containsExactly("APP1", "APP2");
		assertThat(this.runRepository.findById(run.getId()).orElseThrow().getMessage())
			.endsWith("Limit reached (2), other jobs may wait for the next check.");
	}

	@Test
	void aSecondCheckStartsWithTheJobsNotConfirmedYet() {
		apply(job("A1", true, null, LONG_AGO), ApplicationStatus.SAVED);
		apply(job("A2", true, null, LONG_AGO.plusDays(1)), ApplicationStatus.SAVED);
		apply(job("A3", true, null, LONG_AGO.plusDays(2)), ApplicationStatus.SAVED);
		this.source.respondToOpenCheckWith((job) -> Optional.of(true));

		verifier(2, 14).run(newRun().getId(), this.source);
		verifier(2, 14).run(newRun().getId(), this.source);

		assertThat(this.source.openCalls()).containsExactly("A1", "A2", "A3", "A1");
	}

	// ---- ProfileJobSearch: the recent jobs of a profile

	@Test
	void matchingJobIdsUsesTheSameRulesAsTheProfileSearch() {
		long profileId = profile(Level.JUNIOR);
		LocalDateTime recent = LocalDateTime.now().minusDays(1);
		Job match = job("MATCH", true, recent, LONG_AGO, Level.JUNIOR);
		job("WRONG", true, recent, LONG_AGO, Level.SENIOR);
		job("OLD", true, LONG_AGO, LONG_AGO, Level.JUNIOR);

		assertThat(this.profileJobSearch.matchingJobIds(profileId, LocalDateTime.now().minusDays(14)))
			.containsExactly(match.getId());
		assertThat(this.profileJobSearch.matchingJobIds(profileId, LONG_AGO.minusDays(1))).hasSize(2);
	}

	private Job job(String externalId, boolean active, LocalDateTime publishedAt, LocalDateTime syncedAt) {
		return job(externalId, active, publishedAt, syncedAt, null);
	}

	private Job job(String externalId, boolean active, LocalDateTime publishedAt, LocalDateTime syncedAt, Level level) {
		return this.jobRepository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Title " + externalId)
			.company("Company " + externalId)
			.level(level)
			.area(Area.BACKEND)
			.workMode(WorkMode.REMOTE)
			.publishedAt(publishedAt)
			.active(active)
			.syncedAt(syncedAt)
			.build());
	}

	private void apply(Job job, ApplicationStatus status) {
		this.applicationRepository
			.save(new JobApplication(this.userId, job.getId(), status, null, LocalDateTime.now()));
	}

	private long profile(Level level) {
		return this.profileRepository
			.save(new Profile(this.userId, "Profile " + level, level, Area.BACKEND, WorkMode.REMOTE, null, null, null,
					null))
			.getId();
	}

	private Job find(String externalId) {
		return this.jobRepository.findBySourceAndExternalId(Source.MEU_PADRINHO, externalId).orElseThrow();
	}

	private OpenJobVerifier verifier(int maxVerifications, int recentDays) {
		SyncProperties properties = new SyncProperties(20, Duration.ofMinutes(30), 30, maxVerifications,
				new SyncProperties.Verify(recentDays), new SyncProperties.Schedule(false, "0 0 7 * * *", ""),
				new SyncProperties.AiEnrichment(false, 30, 7));
		OpenJobPicker picker = new OpenJobPicker(this.applicationRepository, this.profileRepository,
				this.profileJobSearch, this.jobRepository, properties, this.clock);
		return new OpenJobVerifier(this.runRepository, picker, this.writer, properties, this.clock);
	}

	private SyncRun newRun() {
		return this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now(this.clock)));
	}

}
