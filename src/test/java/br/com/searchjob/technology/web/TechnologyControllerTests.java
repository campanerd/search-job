package br.com.searchjob.technology.web;

import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
@AutoConfigureMockMvc
class TechnologyControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private TechnologyRepository repository;

	@Autowired
	private ProfileTechnologyRepository profileTechnologyRepository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@BeforeEach
	void setUp() {
		cleanTables();
	}

	// Deixa as tabelas vazias para as outras classes de teste (o banco em memória é
	// compartilhado entre elas)
	@AfterEach
	void cleanTables() {
		this.profileTechnologyRepository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.repository.deleteAll();
	}

	@Test
	void returnsAnEmptyListWhenThereAreNoTechnologies() throws Exception {
		this.mockMvc.perform(get("/technologies"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void listsTechnologiesOrderedByNameIgnoringCase() throws Exception {
		save("spring", "PHP", "Java", "docker");

		this.mockMvc.perform(get("/technologies"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(4))
			.andExpect(jsonPath("$[0].name").value("docker"))
			.andExpect(jsonPath("$[0].id").isNumber())
			.andExpect(jsonPath("$[1].name").value("Java"))
			.andExpect(jsonPath("$[2].name").value("PHP"))
			.andExpect(jsonPath("$[3].name").value("spring"));
	}

	@Test
	void filtersByPartOfTheNameIgnoringCase() throws Exception {
		save("Java", "JavaScript", "Spring", "Docker");

		this.mockMvc.perform(get("/technologies").param("name", "JAVA"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].name").value("Java"))
			.andExpect(jsonPath("$[1].name").value("JavaScript"));

		this.mockMvc.perform(get("/technologies").param("name", "rin"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].name").value("Spring"));
	}

	@Test
	void returnsAnEmptyListWhenNoNameMatches() throws Exception {
		save("Java", "Spring");

		this.mockMvc.perform(get("/technologies").param("name", "cobol"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void treatsPercentSignAsPlainTextInTheFilter() throws Exception {
		save("Java", "Spring");

		this.mockMvc.perform(get("/technologies").param("name", "%"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void appliesTheLimitAfterOrderingByName() throws Exception {
		save("Delta", "alpha", "Charlie", "bravo");

		this.mockMvc.perform(get("/technologies").param("limit", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].name").value("alpha"))
			.andExpect(jsonPath("$[1].name").value("bravo"));
	}

	@Test
	void acceptsTheLimitBoundaries() throws Exception {
		save("Java");

		this.mockMvc.perform(get("/technologies").param("limit", "1")).andExpect(status().isOk());
		this.mockMvc.perform(get("/technologies").param("limit", "200")).andExpect(status().isOk());
	}

	@Test
	void usesTheDefaultLimitOf50() throws Exception {
		for (int i = 0; i < 55; i++) {
			this.repository.save(new Technology(String.format("tech%02d", i)));
		}

		this.mockMvc.perform(get("/technologies"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(50))
			.andExpect(jsonPath("$[0].name").value("tech00"))
			.andExpect(jsonPath("$[49].name").value("tech49"));
	}

	@Test
	void rejectsLimitOutsideOneToTwoHundred() throws Exception {
		this.mockMvc.perform(get("/technologies").param("limit", "0")).andExpect(status().isBadRequest());
		this.mockMvc.perform(get("/technologies").param("limit", "201")).andExpect(status().isBadRequest());
		this.mockMvc.perform(get("/technologies").param("limit", "-5")).andExpect(status().isBadRequest());
		this.mockMvc.perform(get("/technologies").param("limit", "abc")).andExpect(status().isBadRequest());
	}

	@Test
	void documentsTheApiInTheOpenApiDescription() throws Exception {
		this.mockMvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paths['/technologies'].get.tags[0]").value("Technologies"))
			.andExpect(jsonPath("$.paths['/technologies'].get.summary").value("List technologies"))
			.andExpect(jsonPath("$.paths['/technologies'].get.responses['200']").exists())
			.andExpect(jsonPath("$.paths['/technologies'].get.responses['400']").exists());
	}

	private void save(String... names) {
		for (String name : names) {
			this.repository.save(new Technology(name));
		}
	}

}
