package br.com.searchjob.ai.web;

import br.com.searchjob.ai.AiTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The daily limit of requests to the model (2 here) is shared by all the AI APIs. */
@SpringBootTest(properties = { "spring.datasource.url=jdbc:sqlite::memory:", "ai.enabled=true",
		"ai.api-key=test-key-123", "ai.max-requests-per-day=2" })
@AutoConfigureMockMvc
@Import(AiTestConfiguration.class)
class AiQuotaTests extends AiControllerTestSupport {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void aboveTheDailyLimitTheApiAnswers429InPortugueseWithoutCallingTheModel() throws Exception {
		long userId = createUser("Davi", null);
		long profileId = createProfile(userId, "Backend", "Quero backend");
		long first = createJob("ext-1", "Java Developer", "Java e SQL");
		long second = createJob("ext-2", "Kotlin Developer", "Kotlin");
		long third = createJob("ext-3", "Go Developer", "Go");
		this.fakeAi.reply("{\"requirements\": []}");
		this.fakeAi.reply("{\"technologies\": []}");

		this.mockMvc.perform(post("/jobs/" + first + "/analysis?userId=" + userId)).andExpect(status().isOk());
		this.mockMvc.perform(post("/profiles/" + profileId + "/ai/suggest")).andExpect(status().isOk());

		// Rule: above ai.max-requests-per-day the API answers 429
		this.mockMvc.perform(post("/jobs/" + third + "/analysis?userId=" + userId))
			.andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.status").value(429))
			.andExpect(jsonPath("$.detail").value(containsString("limite diário de 2 requisições")));
		// the limit is shared by all the AI APIs, and a saved analysis asked again
		// (refresh) needs it too
		this.mockMvc.perform(post("/jobs/" + first + "/analysis?userId=" + userId + "&refresh=true"))
			.andExpect(status().isTooManyRequests());
		this.mockMvc.perform(post("/profiles/" + profileId + "/ai/suggest")).andExpect(status().isTooManyRequests());
		this.mockMvc
			.perform(post("/users/" + userId + "/jobs/" + second + "/answers").contentType(MediaType.APPLICATION_JSON)
				.content("{\"question\": \"Por quê?\"}"))
			.andExpect(status().isTooManyRequests());

		assertThat(this.fakeAi.requests()).hasSize(2);
		assertThat(this.analysisRepository.count()).isEqualTo(1);
		assertThat(this.answerRepository.count()).isZero();
	}

}
