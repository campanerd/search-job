package br.com.searchjob.sync;

import br.com.searchjob.auth.config.SyncTokenAuthorizationManager;
import static br.com.searchjob.support.LoggedInMockMvcConfiguration.SYNC_TOKEN;

import br.com.searchjob.job.enums.Source;
import org.springframework.jdbc.core.JdbcTemplate;
import br.com.searchjob.support.TestTables;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.model.JobApplication;
import br.com.searchjob.jobapplication.repository.JobApplicationRepository;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SyncRunRepository;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code POST /sync/verify} (issue #51) through the API, with a fake source and an
 * executor that only runs the work when the test says so.
 */
@SpringBootTest(properties = "auth.sync-token=" + SYNC_TOKEN)
@AutoConfigureMockMvc
@Import(SyncTestConfiguration.class)
class SyncVerifyControllerTests {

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
	private JobRepository jobRepository;

	@Autowired
	private JobApplicationRepository applicationRepository;

	@Autowired
	private UserRepository userRepository;

	private long userId;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.source.reset();
		this.executor.discard();
		this.userId = this.userRepository.save(new User("Davi")).getId();
	}

	@AfterEach
	void cleanTables() {
		TestTables.clear(this.jdbcTemplate);
	}

	@Test
	void answers202WithARunningRunAndOnlyWorksWhenTheExecutorRuns() throws Exception {
		Job job = savedJob("A1");
		this.applicationRepository
			.save(new JobApplication(this.userId, job.getId(), ApplicationStatus.SAVED, null, LocalDateTime.now()));
		this.source.respondToOpenCheckWith((found) -> Optional.of(false));

		ResultActions response = startVerification().andExpect(status().isAccepted())
			.andExpect(jsonPath("$.runs.length()").value(1))
			.andExpect(jsonPath("$.runs[0].source").value("MEU_PADRINHO"))
			.andExpect(jsonPath("$.runs[0].status").value("RUNNING"))
			// Himalayas, API BR and ITJobs cannot be checked, so they are not even listed
			.andExpect(jsonPath("$.disabledSources.length()").value(0));
		long runId = ((Number) JsonPath.read(response.andReturn().getResponse().getContentAsString(), "$.runs[0].id"))
			.longValue();

		assertThat(this.source.openCalls()).isEmpty();
		assertThat(this.jobRepository.findById(job.getId()).orElseThrow().isActive()).isTrue();

		this.executor.drain();

		this.mockMvc.perform(get("/sync/runs/" + runId))
			.andExpect(jsonPath("$.status").value("SUCCEEDED"))
			.andExpect(jsonPath("$.readCount").value(1))
			.andExpect(jsonPath("$.deactivatedCount").value(1))
			.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Open-job check")));
		assertThat(this.jobRepository.findById(job.getId()).orElseThrow().isActive()).isFalse();
	}

	@Test
	void worksWithoutABodyAndWithAnExplicitSource() throws Exception {
		this.source.respondToOpenCheckWith((found) -> Optional.of(true));

		this.mockMvc.perform(post("/sync/verify").header(SyncTokenAuthorizationManager.HEADER, SYNC_TOKEN))
			.andExpect(status().isAccepted());
		this.executor.drain();
		verifyWith("{\"source\":\"MEU_PADRINHO\"}").andExpect(status().isAccepted());
	}

	@Test
	void answers409WhileASyncOrACheckIsRunning() throws Exception {
		this.source.respondToOpenCheckWith((found) -> Optional.of(true));
		this.runRepository.save(new SyncRun(Source.MEU_PADRINHO, LocalDateTime.now()));

		startVerification().andExpect(status().isConflict())
			.andExpect(status().reason("A sync is already running; wait for it to finish"));

		assertThat(this.runRepository.count()).isEqualTo(1);
		assertThat(this.executor.pending()).isZero();
	}

	@Test
	void secondCheckRightAfterTheFirstAnswers409() throws Exception {
		this.source.respondToOpenCheckWith((found) -> Optional.of(true));

		startVerification().andExpect(status().isAccepted());
		startVerification().andExpect(status().isConflict());

		assertThat(this.runRepository.count()).isEqualTo(1);
		this.executor.drain();
		assertThat(this.runRepository.findAll())
			.allSatisfy((run) -> assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED));
	}

	@Test
	void runningCheckBlocksASyncToo() throws Exception {
		this.source.respondToOpenCheckWith((found) -> Optional.of(true));

		startVerification().andExpect(status().isAccepted());

		this.mockMvc.perform(post("/sync").header(SyncTokenAuthorizationManager.HEADER, SYNC_TOKEN))
			.andExpect(status().isConflict());
	}

	@Test
	void disabledSourceAnswers409AndNoRunIsCreated() throws Exception {
		this.source.respondToOpenCheckWith((found) -> Optional.of(true));
		this.source.setEnabled(false);

		startVerification().andExpect(status().isConflict())
			.andExpect(status().reason(org.hamcrest.Matchers.startsWith("No job source is enabled")));
		verifyWith("{\"source\":\"MEU_PADRINHO\"}").andExpect(status().isConflict())
			.andExpect(status().reason(org.hamcrest.Matchers.containsString("is disabled")));

		assertThat(this.runRepository.count()).isZero();
		assertThat(this.executor.pending()).isZero();
	}

	@Test
	void sourceThatCannotCheckJobsAnswers409() throws Exception {
		// The fake keeps the default: it cannot check jobs
		startVerification().andExpect(status().isConflict())
			.andExpect(status().reason(org.hamcrest.Matchers.startsWith("No job source is enabled")));
		verifyWith("{\"source\":\"HIMALAYAS\"}").andExpect(status().isConflict())
			.andExpect(status().reason(org.hamcrest.Matchers.containsString("has no open-job check")));

		assertThat(this.runRepository.count()).isZero();
	}

	@Test
	void unknownSourceNameIsRejectedWith400() throws Exception {
		verifyWith("{\"source\":\"NOPE\"}").andExpect(status().isBadRequest());
	}

	private Job savedJob(String externalId) {
		return this.jobRepository.save(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Title " + externalId)
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 1, 1, 0, 0))
			.build());
	}

	private ResultActions startVerification() throws Exception {
		return this.mockMvc.perform(post("/sync/verify").header(SyncTokenAuthorizationManager.HEADER, SYNC_TOKEN));
	}

	private ResultActions verifyWith(String json) throws Exception {
		return this.mockMvc.perform(post("/sync/verify").header(SyncTokenAuthorizationManager.HEADER, SYNC_TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(json));
	}

}
