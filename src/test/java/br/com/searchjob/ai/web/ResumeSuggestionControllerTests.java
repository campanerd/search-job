package br.com.searchjob.ai.web;

import br.com.searchjob.ai.AiTestConfiguration;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.service.PdfTextReaderTests;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Résumés with invented data; the model is a fake. */
@SpringBootTest(properties = { "ai.enabled=true", "ai.api-key=test-key-123" })
@AutoConfigureMockMvc
@Import(AiTestConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ResumeSuggestionControllerTests extends AiControllerTestSupport {

	private static final String URL = "/users/me/resume/suggest";

	private static final String RESUME = "Ana Souza - ana@example.com - (11) 98765-4321 - Estudante de ADS na Fatec, "
			+ "projetos com Java, Spring Boot e PostgreSQL";

	private static final String REPLY = """
			{"level": "JUNIOR", "area": "BACKEND", "workMode": null, "contractType": "WHATEVER",
			 "technologies": [{"name": "java", "requirement": "REQUIRED"}, {"name": "Quarkus"}],
			 "summary": "Estudo ADS e uso Java. Contato: ana@example.com"}""";

	@Autowired
	private MockMvc mockMvc;

	@Test
	void suggestsFromAPdfWithoutContactsAndWithoutSavingOrLogging(CapturedOutput output) throws Exception {
		createUser("Ana", null);
		long java = technologyId("Java");
		this.fakeAi.reply(REPLY);

		pdf(PdfTextReaderTests.pdf(null, RESUME)).andExpect(status().isOk())
			.andExpect(jsonPath("$.level").value("JUNIOR"))
			.andExpect(jsonPath("$.area").value("BACKEND"))
			.andExpect(jsonPath("$.workMode").isEmpty())
			.andExpect(jsonPath("$.contractType").isEmpty())
			.andExpect(jsonPath("$.technologies[0].name").value("Java"))
			.andExpect(jsonPath("$.technologies[0].technologyId").value(java))
			// never REQUIRED: that takes jobs out of the search
			.andExpect(jsonPath("$.technologies[0].requirement").value("PREFERRED"))
			.andExpect(jsonPath("$.technologies[1].technologyId").isEmpty())
			.andExpect(jsonPath("$.summary").value("Estudo ADS e uso Java. Contato: [removido]"));

		assertThat(this.fakeAi.requests()).singleElement()
			.extracting(AiRequest::user)
			.asString()
			.contains("Spring Boot")
			.doesNotContain("ana@example.com", "98765");
		assertThat(this.profileRepository.count()).isZero();
		assertThat(this.technologyRepository.count()).isEqualTo(1);
		assertThat(output).doesNotContain("ana@example.com", "98765-4321", "Estudo ADS", "Estudante de ADS");
	}

	@Test
	void suggestsFromText(CapturedOutput output) throws Exception {
		createUser("Ana", null);
		this.fakeAi.reply(REPLY);

		text(RESUME).andExpect(status().isOk()).andExpect(jsonPath("$.level").value("JUNIOR"));

		assertThat(this.fakeAi.requests().getFirst().user()).doesNotContain("ana@example.com");
		assertThat(output).doesNotContain("ana@example.com", "Estudante de ADS");
	}

	@Test
	void explainsWhatIsWrongWithoutCallingTheModel() throws Exception {
		createUser("Ana", null);

		pdf("<html>".getBytes()).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value(containsString("não é um PDF")));
		pdf(PdfTextReaderTests.pdf(null, "")).andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.detail").value(containsString("escaneado")));
		text("curto").andExpect(status().isUnprocessableEntity())
			.andExpect(jsonPath("$.detail").value(containsString("pouco texto")));
		text(" ").andExpect(status().isBadRequest());
		text("a".repeat(30_001)).andExpect(status().isBadRequest());

		assertThat(this.fakeAi.requests()).isEmpty();
	}

	private ResultActions pdf(byte[] content) throws Exception {
		return this.mockMvc
			.perform(multipart(URL).file(new MockMultipartFile("file", "cv.pdf", "application/pdf", content)));
	}

	private ResultActions text(String text) throws Exception {
		return this.mockMvc
			.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"text\": \"" + text + "\"}"));
	}

}
