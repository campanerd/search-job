package br.com.searchjob.ai.web;

import br.com.searchjob.ai.model.JobAnalysis;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What every AI API does while the AI is off or has no key: 503 with a message in
 * Portuguese, and the model is never called. The two subclasses only change the
 * properties.
 */
abstract class AiUnavailableTestSupport extends AiControllerTestSupport {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void everyAiApiAnswers503InPortugueseAndNeverCallsTheModel() throws Exception {
		long userId = createUser("Davi", "Sobre mim");
		long profileId = createProfile(userId, "Backend", "Quero backend");
		long jobId = createJob("ext-1", "Java Developer", "Java e SQL");

		this.mockMvc.perform(post("/jobs/" + jobId + "/analysis?userId=" + userId))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.status").value(503))
			.andExpect(jsonPath("$.title").value("Service Unavailable"))
			.andExpect(jsonPath("$.detail").value(containsString("A IA está desligada")))
			.andExpect(jsonPath("$.detail").value(containsString("AI_API_KEY")));
		this.mockMvc.perform(post("/profiles/" + profileId + "/ai/suggest"))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.detail").value(containsString("A IA está desligada")));
		this.mockMvc
			.perform(post("/users/" + userId + "/jobs/" + jobId + "/answers").contentType(MediaType.APPLICATION_JSON)
				.content("{\"question\": \"Por quê?\"}"))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.detail").value(containsString("A IA está desligada")));

		assertThat(this.fakeAi.requests()).isEmpty();
		assertThat(this.analysisRepository.count()).isZero();
		assertThat(this.answerRepository.count()).isZero();
	}

	@Test
	void theOtherApisKeepWorkingAndASavedAnalysisCanStillBeRead() throws Exception {
		long userId = createUser("Davi", null);
		long jobId = createJob("ext-1", "Java Developer", "Java");
		this.analysisRepository.save(new JobAnalysis(jobId,
				"[{\"name\":\"Java\",\"kind\":\"TECHNOLOGY\",\"required\":true}]", "model-x", LocalDateTime.now()));

		this.mockMvc.perform(get("/users/" + userId)).andExpect(status().isOk());
		this.mockMvc.perform(get("/jobs/" + jobId)).andExpect(status().isOk());
		// the history of the answers can be read and cleaned with the AI off
		this.mockMvc.perform(get("/users/" + userId + "/jobs/" + jobId + "/answers")).andExpect(status().isOk());
		this.mockMvc.perform(get("/jobs/" + jobId + "/analysis?userId=" + userId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.model").value("model-x"));
		// Rule: reading the saved list does not need the model (GET above); the POST
		// needs the AI
		// on even when a list is saved
		this.mockMvc.perform(post("/jobs/" + jobId + "/analysis?userId=" + userId))
			.andExpect(status().isServiceUnavailable());
		this.mockMvc.perform(post("/jobs/" + jobId + "/analysis?userId=" + userId + "&refresh=true"))
			.andExpect(status().isServiceUnavailable());
		// a missing job is still 404, before the AI is checked
		this.mockMvc.perform(post("/jobs/999999/analysis?userId=" + userId)).andExpect(status().isNotFound());
		assertThat(this.fakeAi.requests()).isEmpty();
	}

}
