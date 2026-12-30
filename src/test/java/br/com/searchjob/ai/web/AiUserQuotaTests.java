package br.com.searchjob.ai.web;

import br.com.searchjob.ai.AiTestConfiguration;
import br.com.searchjob.ai.repository.AiUsageRepository;
import br.com.searchjob.support.LoggedInMockMvcConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The daily limit of each USER (2 here), and who does not have it. */
@SpringBootTest(properties = { "ai.enabled=true", "ai.api-key=test-key-123", "ai.max-requests-per-day=1000",
		"ai.max-requests-per-user-per-day=2" })
@AutoConfigureMockMvc
@Import(AiTestConfiguration.class)
class AiUserQuotaTests extends AiControllerTestSupport {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private AiUsageRepository usage;

	@Test
	void aUserAboveTheLimitGets429AndTheOthersKeepTheirs() throws Exception {
		long ana = createUser("Ana", null);
		long davi = createUser("Davi", null);
		long job = createJob("ext-1", "Java Developer", "Java e SQL");
		repliesReady(3);

		analyze(davi, job).andExpect(status().isOk());
		analyze(davi, job).andExpect(status().isOk());
		analyze(davi, job).andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.detail").value(containsString("Você já usou a IA 2 vezes hoje")));
		// the limit is shared by the AI APIs
		this.mockMvc
			.perform(post("/users/me/jobs/" + job + "/answers").contentType(MediaType.APPLICATION_JSON)
				.content("{\"question\": \"Por quê?\"}")
				.with(LoggedInMockMvcConfiguration.as(davi)))
			.andExpect(status().isTooManyRequests());

		analyze(ana, job).andExpect(status().isOk());
		assertThat(this.fakeAi.requests()).hasSize(3);
	}

	@Test
	void aSavedAnalysisDoesNotCount() throws Exception {
		long davi = createUser("Davi", null);
		long job = createJob("ext-1", "Java Developer", "Java e SQL");
		repliesReady(1);

		for (int i = 0; i < 5; i++) {
			this.mockMvc.perform(post("/jobs/" + job + "/analysis")).andExpect(status().isOk());
		}

		assertThat(this.fakeAi.requests()).hasSize(1);
		assertThat(used(davi)).isEqualTo(1);
	}

	@Test
	void devAndAdminHaveNoLimitOfTheirOwn() throws Exception {
		long job = createJob("ext-1", "Java Developer", "Java e SQL");
		repliesReady(6);

		for (String role : new String[] { "DEV", "ADMIN" }) {
			long user = createUser(role, null);
			this.jdbc.update("UPDATE app_user SET role = ? WHERE id = ?", role, user);
			for (int i = 0; i < 3; i++) {
				analyze(user, job).andExpect(status().isOk());
			}
		}

		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM ai_usage", Integer.class)).isZero();
	}

	@Test
	void theLimitStartsAgainTheNextDayAndGoesAwayWithTheUser() {
		long davi = createUser("Davi", null);
		LocalDate today = LocalDate.of(2026, 12, 29);

		assertThat(this.usage.tryAcquire(davi, today, 1)).isTrue();
		assertThat(this.usage.tryAcquire(davi, today, 1)).isFalse();
		assertThat(this.usage.tryAcquire(davi, today.plusDays(1), 1)).isTrue();

		this.userRepository.deleteById(davi);
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM ai_usage", Integer.class)).isZero();
	}

	@Test
	void requestsAtTheSameTimeDoNotPassTheLimit() throws Exception {
		long davi = createUser("Davi", null);
		LocalDate today = LocalDate.of(2026, 12, 29);
		Callable<Boolean> acquire = () -> this.usage.tryAcquire(davi, today, 5);

		try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
			long accepted = 0;
			for (var result : executor.invokeAll(IntStream.range(0, 20).mapToObj((i) -> acquire).toList())) {
				accepted += result.get() ? 1 : 0;
			}
			assertThat(accepted).isEqualTo(5);
		}
	}

	private ResultActions analyze(long userId, long jobId) throws Exception {
		return this.mockMvc
			.perform(post("/jobs/" + jobId + "/analysis?refresh=true").with(LoggedInMockMvcConfiguration.as(userId)));
	}

	private void repliesReady(int count) {
		for (int i = 0; i < count; i++) {
			this.fakeAi.reply("{\"requirements\": []}");
		}
	}

	private int used(long userId) {
		return this.jdbc.queryForObject("SELECT requests FROM ai_usage WHERE user_id = ?", Integer.class, userId);
	}

}
