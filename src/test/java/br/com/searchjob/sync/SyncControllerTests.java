package br.com.searchjob.sync;

import br.com.searchjob.auth.config.SyncTokenAuthorizationManager;
import static br.com.searchjob.support.LoggedInMockMvcConfiguration.SYNC_TOKEN;

import br.com.searchjob.job.enums.Source;
import org.springframework.jdbc.core.JdbcTemplate;
import br.com.searchjob.support.TestTables;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.Search;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SearchRepository;
import br.com.searchjob.sync.repository.SyncRunRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The manual sync through the API, with a fake source (no network) and an executor that
 * only runs the work when the test says so.
 */
@SpringBootTest(properties = "auth.sync-token=" + SYNC_TOKEN)
@AutoConfigureMockMvc
@Import(SyncTestConfiguration.class)
class SyncControllerTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MockMvc mockMvc;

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
	private TechnologyRepository technologyRepository;

	@Autowired
	private ProfileRepository profileRepository;

	@Autowired
	private ProfileTechnologyRepository profileTechnologyRepository;

	@Autowired
	private UserRepository userRepository;

	private long userId;

	@BeforeEach
	void cleanTablesAndPrepare() {
		cleanTables();
		this.source.reset();
		this.executor.discard();
		this.userId = this.userRepository.save(new User("Davi")).getId();
	}

	// O banco é compartilhado entre as classes de teste do mesmo contexto: filhos antes
	// dos pais
	@AfterEach
	void cleanTables() {
		TestTables.clear(this.jdbcTemplate);
	}

	// ---- start: answers right away, works in the background

	@Test
	void startAnswers202WithARunningRunAndOnlyWorksWhenTheExecutorRuns() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(job("A1"), job("A2")), 2));

		ResultActions response = startSync().andExpect(status().isAccepted())
			.andExpect(jsonPath("$.runs.length()").value(1))
			.andExpect(jsonPath("$.runs[0].source").value("MEU_PADRINHO"))
			.andExpect(jsonPath("$.runs[0].status").value("RUNNING"))
			.andExpect(jsonPath("$.runs[0].finishedAt").doesNotExist())
			.andExpect(jsonPath("$.disabledSources",
					org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("MEU_PADRINHO"))));
		long runId = runId(response);

		// Nothing happened yet: the work is queued, not done
		assertThat(this.source.calls()).isEmpty();
		assertThat(this.jobRepository.count()).isZero();
		getRun(runId).andExpect(jsonPath("$.status").value("RUNNING"));

		this.executor.drain();

		getRun(runId).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("SUCCEEDED"))
			.andExpect(jsonPath("$.finishedAt").exists())
			.andExpect(jsonPath("$.readCount").value(2))
			.andExpect(jsonPath("$.newCount").value(2))
			.andExpect(jsonPath("$.updatedCount").value(0))
			.andExpect(jsonPath("$.deactivatedCount").value(0))
			.andExpect(jsonPath("$.overflow").value(false))
			.andExpect(jsonPath("$.message").value("Searches made: 1."));
		assertThat(this.jobRepository.count()).isEqualTo(2);
	}

	@Test
	void startWorksWithoutABody() throws Exception {
		profile("Backend", Level.JUNIOR);

		this.mockMvc.perform(post("/sync").header(SyncTokenAuthorizationManager.HEADER, SYNC_TOKEN))
			.andExpect(status().isAccepted());
	}

	@Test
	void savedJobsKeepTheFieldsOfTheSource() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(job("A1")), 1));

		startSync();
		this.executor.drain();

		Job saved = this.jobRepository.findBySourceAndExternalId(Source.MEU_PADRINHO, "A1").orElseThrow();
		assertThat(saved.getTitle()).isEqualTo("Title A1");
		assertThat(saved.getCompany()).isEqualTo("Acme");
		assertThat(saved.isActive()).isTrue();
	}

	@Test
	void theSourceIsReadWithNoTransactionOpen() throws Exception {
		// Pool of one connection: a transaction around the HTTP call would hold it
		profile("Backend", Level.JUNIOR);
		profile("Frontend", Level.MID);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(job("A1")), 1));

		startSync();
		this.executor.drain();

		assertThat(this.source.transactionOpenDuringCalls()).hasSize(2).containsOnly(false);
	}

	// ---- only new jobs are saved

	@Test
	void knownJobIsNotOverwrittenOnlyMarkedAsSeen() throws Exception {
		profile("Backend", Level.JUNIOR);
		LocalDateTime longAgo = LocalDateTime.of(2026, 1, 1, 0, 0);
		Job stored = Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("A1")
			.title("Stored title")
			.active(true)
			.syncedAt(longAgo)
			.build();
		this.jobRepository.save(stored);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(job("A1"), job("A2")), 2));

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.readCount").value(2))
			.andExpect(jsonPath("$.newCount").value(1))
			.andExpect(jsonPath("$.updatedCount").value(1));
		assertThat(this.jobRepository.count()).isEqualTo(2);
		Job a1 = this.jobRepository.findBySourceAndExternalId(Source.MEU_PADRINHO, "A1").orElseThrow();
		assertThat(a1.getTitle()).isEqualTo("Stored title");
		assertThat(a1.getSyncedAt()).isAfter(longAgo);
	}

	@Test
	void runningTheSyncAgainDoesNotDuplicateJobsOrTechnologies() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(job("A1"), job("A2")), 2,
				Map.of("A1", List.of("Java", "SQL"), "A2", List.of("Java"))));

		startSync();
		this.executor.drain();
		long second = runId(startSync());
		this.executor.drain();

		getRun(second).andExpect(jsonPath("$.status").value("SUCCEEDED"))
			.andExpect(jsonPath("$.newCount").value(0))
			.andExpect(jsonPath("$.updatedCount").value(2));
		assertThat(this.jobRepository.count()).isEqualTo(2);
		assertThat(this.technologyRepository.count()).isEqualTo(2);
		assertThat(this.jobTechnologyRepository.count()).isEqualTo(3);
	}

	@Test
	void jobClosedInTheSourceBecomesInactiveAndIsCounted() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.jobRepository.save(job("A1"));
		Job closed = Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId("A1")
			.title("Title A1")
			.active(false)
			.syncedAt(LocalDateTime.now())
			.build();
		this.source.alwaysRespondWith(new JobSearchResult(List.of(closed), 1));

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.updatedCount").value(1)).andExpect(jsonPath("$.deactivatedCount").value(1));
		assertThat(this.jobRepository.findBySourceAndExternalId(Source.MEU_PADRINHO, "A1").orElseThrow().isActive())
			.isFalse();
	}

	@Test
	void technologiesOfTheSourceAreStoredOnceEvenWithDifferentCase() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(job("A1"), job("A2")), 2,
				Map.of("A1", List.of("Java", "java ", "SQL", " "), "A2", List.of("JAVA"))));

		startSync();
		this.executor.drain();

		assertThat(this.technologyRepository.findAll()).extracting(Technology::getName)
			.containsExactlyInAnyOrder("Java", "SQL");
		assertThat(this.jobTechnologyRepository.count()).isEqualTo(3);
	}

	// ---- overflow: the source says the read was cut short and every job read was new

	@Test
	void truncatedReadWithOnlyNewJobsMarksOverflowAndWarns() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.alwaysRespondWith(
				new JobSearchResult(List.of(job("A1"), job("A2"), job("A3")), 500, Map.of(), true, List.of()));

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.status").value("SUCCEEDED"))
			.andExpect(jsonPath("$.newCount").value(3))
			.andExpect(jsonPath("$.overflow").value(true))
			.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Overflow in 1 search(es)")));
	}

	@Test
	void truncatedReadWithAKnownJobIsNotOverflow() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.jobRepository.save(job("A2"));
		this.source.alwaysRespondWith(
				new JobSearchResult(List.of(job("A1"), job("A2"), job("A3")), 500, Map.of(), true, List.of()));

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.overflow").value(false));
	}

	@Test
	void readThatWasNotCutShortIsNotOverflowEvenIfItIsBiggerThanAPageAndEverythingIsNew() throws Exception {
		// A source that reads several pages (Himalayas, API BR, ITJobs) returns more than
		// one
		// page on the first run, all of it new: that is not overflow when it read
		// everything
		profile("Backend", Level.JUNIOR);
		this.source.setPageSize(3);
		this.source
			.alwaysRespondWith(new JobSearchResult(List.of(job("A1"), job("A2"), job("A3"), job("A4"), job("A5")), 5));

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.newCount").value(5)).andExpect(jsonPath("$.overflow").value(false));
	}

	@Test
	void warningsOfTheSourceGoToTheMessageOfTheRun() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.alwaysRespondWith(new JobSearchResult(List.of(job("A1")), 1, Map.of(), false,
				List.of("Himalayas search stopped early at country BR, so some jobs may be missing")));

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.status").value("SUCCEEDED"))
			.andExpect(jsonPath("$.overflow").value(false))
			.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers
				.containsString("Himalayas search stopped early at country BR, so some jobs may be missing")));
	}

	// ---- one at a time

	@Test
	void startWhileAnotherSyncIsRunningAnswers409AndCreatesNothing() throws Exception {
		profile("Backend", Level.JUNIOR);
		startSync().andExpect(status().isAccepted());

		startSync().andExpect(status().isConflict())
			.andExpect(status().reason("A sync is already running; wait for it to finish"));

		assertThat(this.runRepository.count()).isEqualTo(1);
		assertThat(this.executor.pending()).isEqualTo(1);
	}

	@Test
	void canStartAgainWhenTheLastSyncFinished() throws Exception {
		profile("Backend", Level.JUNIOR);
		startSync().andExpect(status().isAccepted());
		this.executor.drain();

		startSync().andExpect(status().isAccepted());

		assertThat(this.runRepository.count()).isEqualTo(2);
	}

	@Test
	void runningForLessThanThirtyMinutesStillBlocks() throws Exception {
		this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now().minusMinutes(29)));

		startSync().andExpect(status().isConflict());
	}

	@Test
	void runningForMoreThanThirtyMinutesIsAbandonedAndClosedAsFailed() throws Exception {
		SyncRun old = this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now().minusMinutes(31)));
		profile("Backend", Level.JUNIOR);

		startSync().andExpect(status().isAccepted());

		SyncRun closed = this.runRepository.findById(old.getId()).orElseThrow();
		assertThat(closed.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(closed.getMessage()).startsWith("Abandoned");
		assertThat(closed.getFinishedAt()).isNotNull();
	}

	// ---- failures

	@Test
	void sourceFailureEndsTheRunAsFailedKeepingWhatWasDone() throws Exception {
		long java = profileWithRequired("Backend", "Java", "SQL");
		assertThat(java).isPositive();
		this.source.respondWith((filter) -> {
			if ("SQL".equals(filter.searchTerm())) {
				throw new JobSourceException("answered with status 500");
			}
			return new JobSearchResult(List.of(job("A1"), job("A2")), 2);
		});

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.finishedAt").exists())
			.andExpect(jsonPath("$.readCount").value(2))
			.andExpect(jsonPath("$.newCount").value(2))
			.andExpect(jsonPath("$.message")
				.value(org.hamcrest.Matchers.startsWith("Source failed: answered with status 500")));
		assertThat(this.jobRepository.count()).isEqualTo(2);
		// A failed search is not recorded as run; the one that worked is
		assertThat(this.searchRepository.findAll()).hasSize(1);
	}

	@Test
	void unexpectedErrorEndsTheRunAsFailedWithoutLeakingTheDetail() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.respondWith((filter) -> {
			throw new IllegalStateException("secret internal detail");
		});

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Unexpected error while syncing")))
			.andExpect(jsonPath("$.message")
				.value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
	}

	@Test
	void sourceThatRefusesBecauseItIsDisabledFailsTheRun() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.respondWith((filter) -> {
			throw new JobSourceDisabledException("source is disabled");
		});

		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Source is disabled")));
	}

	@Test
	void disabledSourceAnswers409AndNoRunIsCreated() throws Exception {
		profile("Backend", Level.JUNIOR);
		this.source.setEnabled(false);

		startSync().andExpect(status().isConflict())
			.andExpect(status().reason(org.hamcrest.Matchers.startsWith("No job source is enabled")));
		startSync("{\"source\":\"MEU_PADRINHO\"}").andExpect(status().isConflict())
			.andExpect(status().reason(org.hamcrest.Matchers.containsString("is disabled")));

		assertThat(this.runRepository.count()).isZero();
		assertThat(this.executor.pending()).isZero();
		assertThat(this.source.calls()).isEmpty();
	}

	@Test
	void disabledSourceAskedByNameSaysWhatToTurnOn() throws Exception {
		startSync("{\"source\":\"ITJOBS\"}").andExpect(status().isConflict())
			.andExpect(status().reason("Source ITJOBS is disabled; turn on ITJOBS (test hint)"));

		assertThat(this.runRepository.count()).isZero();
	}

	// ---- what is searched

	@Test
	void profilesWithTheSameFilterShareOneSearch() throws Exception {
		profile("Backend 1", Level.JUNIOR);
		profile("Backend 2", Level.JUNIOR);
		profile("Pleno", Level.MID);

		long runId = runId(startSync());
		this.executor.drain();

		assertThat(this.source.calls()).hasSize(2);
		getRun(runId).andExpect(jsonPath("$.message").value("Searches made: 2."));
		assertThat(this.searchRepository.findAll()).extracting(Search::getQueryKey)
			.containsExactlyInAnyOrder("MEU_PADRINHO|levels=JUNIOR|areas=BACKEND|workModes=REMOTE|contractTypes=|term=",
					"MEU_PADRINHO|levels=MID|areas=BACKEND|workModes=REMOTE|contractTypes=|term=");
		assertThat(this.searchRepository.findAll())
			.allSatisfy((search) -> assertThat(search.getLastRunAt()).isNotNull());
	}

	@Test
	void eachRequiredTechnologyIsOneSearchTermAndOtherRequirementsAreNotSearched() throws Exception {
		long profileId = profileWithRequired("Backend", "Java", "SQL");
		Technology docker = this.technologyRepository.save(new Technology("Docker"));
		Technology spring = this.technologyRepository.save(new Technology("Spring"));
		this.profileTechnologyRepository.save(new ProfileTechnology(profileId, docker.getId(), Requirement.PREFERRED));
		this.profileTechnologyRepository.save(new ProfileTechnology(profileId, spring.getId(), Requirement.AVOID));

		startSync();
		this.executor.drain();

		assertThat(this.source.calls()).extracting(JobFilter::searchTerm).containsExactlyInAnyOrder("Java", "SQL");
		assertThat(this.source.calls()).allSatisfy((filter) -> {
			assertThat(filter.levels()).containsExactly(Level.JUNIOR);
			assertThat(filter.areas()).containsExactly(Area.BACKEND);
			assertThat(filter.workModes()).containsExactly(WorkMode.REMOTE);
		});
	}

	@Test
	void profileIdsLimitTheSyncToThoseProfiles() throws Exception {
		long junior = profile("Junior", Level.JUNIOR);
		profile("Mid", Level.MID);

		startSync("{\"profileIds\":[" + junior + "]}").andExpect(status().isAccepted());
		this.executor.drain();

		assertThat(this.source.calls()).hasSize(1);
		assertThat(this.source.calls().get(0).levels()).containsExactly(Level.JUNIOR);
	}

	@Test
	void unknownProfileAnswers404AndNoRunIsCreated() throws Exception {
		long junior = profile("Junior", Level.JUNIOR);

		startSync("{\"profileIds\":[" + junior + ",9999]}").andExpect(status().isNotFound())
			.andExpect(status().reason("Profile(s) not found: [9999]"));

		assertThat(this.runRepository.count()).isZero();
	}

	@Test
	void withoutProfilesTheRunSucceedsWithNothingToSearch() throws Exception {
		long runId = runId(startSync());
		this.executor.drain();

		getRun(runId).andExpect(jsonPath("$.status").value("SUCCEEDED"))
			.andExpect(jsonPath("$.readCount").value(0))
			.andExpect(jsonPath("$.message").value("No profile to search."));
		assertThat(this.source.calls()).isEmpty();
	}

	// ---- validation

	@Test
	void unknownSourceNameIsRejectedWith400() throws Exception {
		startSync("{\"source\":\"NOPE\"}").andExpect(status().isBadRequest());
	}

	@Test
	void nullProfileIdIsRejectedWith400() throws Exception {
		startSync("{\"profileIds\":[null]}").andExpect(status().isBadRequest());
	}

	@Test
	void tooManyProfileIdsIsRejectedWith400() throws Exception {
		List<String> ids = new ArrayList<>();
		for (int i = 1; i <= 101; i++) {
			ids.add(String.valueOf(i));
		}

		startSync("{\"profileIds\":[" + String.join(",", ids) + "]}").andExpect(status().isBadRequest());
	}

	// ---- runs list and get

	@Test
	void listsRunsNewestFirstWithPagination() throws Exception {
		LocalDateTime base = LocalDateTime.of(2026, 12, 1, 8, 0);
		long first = finishedRun(base);
		long second = finishedRun(base.plusHours(1));
		long third = finishedRun(base.plusHours(2));

		this.mockMvc.perform(get("/sync/runs").param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].id").value(third))
			.andExpect(jsonPath("$.items[1].id").value(second))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(2))
			.andExpect(jsonPath("$.totalItems").value(3))
			.andExpect(jsonPath("$.totalPages").value(2));
		this.mockMvc.perform(get("/sync/runs").param("size", "2").param("page", "1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].id").value(first));
	}

	@Test
	void listRunsIsEmptyWhenThereAreNone() throws Exception {
		this.mockMvc.perform(get("/sync/runs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.totalItems").value(0));
	}

	@Test
	void listRunsRejectsInvalidPaging() throws Exception {
		this.mockMvc.perform(get("/sync/runs").param("page", "-1")).andExpect(status().isBadRequest());
		this.mockMvc.perform(get("/sync/runs").param("size", "0")).andExpect(status().isBadRequest());
		this.mockMvc.perform(get("/sync/runs").param("size", "101")).andExpect(status().isBadRequest());
	}

	@Test
	void getRunThatDoesNotExistAnswers404() throws Exception {
		getRun(9999).andExpect(status().isNotFound()).andExpect(status().reason("Sync run 9999 not found"));
	}

	// ---- helpers

	private ResultActions startSync() throws Exception {
		return this.mockMvc.perform(post("/sync").header(SyncTokenAuthorizationManager.HEADER, SYNC_TOKEN));
	}

	private ResultActions startSync(String body) throws Exception {
		return this.mockMvc.perform(post("/sync").header(SyncTokenAuthorizationManager.HEADER, SYNC_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private ResultActions getRun(long id) throws Exception {
		return this.mockMvc.perform(get("/sync/runs/" + id));
	}

	private long runId(ResultActions response) throws Exception {
		Number id = JsonPath.read(response.andReturn().getResponse().getContentAsString(), "$.runs[0].id");
		return id.longValue();
	}

	private long finishedRun(LocalDateTime startedAt) {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, startedAt);
		run.succeed(startedAt.plusMinutes(1), 0, 0, 0, 0, false, null);
		return this.runRepository.save(run).getId();
	}

	private long profile(String name, Level level) {
		return this.profileRepository
			.save(new Profile(this.userId, name, level, Area.BACKEND, WorkMode.REMOTE, null, null, null, null))
			.getId();
	}

	private long profileWithRequired(String name, String... technologyNames) {
		long profileId = profile(name, Level.JUNIOR);
		for (String technologyName : technologyNames) {
			Technology technology = this.technologyRepository.save(new Technology(technologyName));
			this.profileTechnologyRepository
				.save(new ProfileTechnology(profileId, technology.getId(), Requirement.REQUIRED));
		}
		return profileId;
	}

	private static Job job(String externalId) {
		return FakeJobSource.job(externalId, "Title " + externalId);
	}

}
