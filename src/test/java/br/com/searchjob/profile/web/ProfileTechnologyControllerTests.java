package br.com.searchjob.profile.web;

import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.repository.UserRepository;
import br.com.searchjob.support.LoggedInMockMvcConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ProfileTechnologyControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ProfileTechnologyRepository repository;

	@Autowired
	private ProfileRepository profileRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	private long userId;

	private long profileId;

	@BeforeEach
	void cleanTablesAndCreateProfile() throws Exception {
		cleanTables();
		this.userId = createUser("Davi");
		LoggedInMockMvcConfiguration.loginAs(this.userId);
		this.profileId = createProfile("Java Backend");
	}

	// Deixa as tabelas vazias para as outras classes de teste (o banco é
	// compartilhado e a profile_technology tem chave estrangeira)
	@AfterEach
	void cleanTables() {
		this.repository.deleteAll();
		this.profileRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	@Test
	void replacesTheListAndReturnsTheSavedTechnologiesOrderedByName() throws Exception {
		String body = "[" + item("Spring", "PREFERRED", 4) + "," + item("java", "REQUIRED", null) + ","
				+ item("PHP", "AVOID", null) + "]";

		replace(this.profileId, body).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].name").value("java"))
			.andExpect(jsonPath("$[0].requirement").value("REQUIRED"))
			.andExpect(jsonPath("$[0].weight").value(1))
			.andExpect(jsonPath("$[0].technologyId").isNumber())
			.andExpect(jsonPath("$[1].name").value("PHP"))
			.andExpect(jsonPath("$[1].requirement").value("AVOID"))
			.andExpect(jsonPath("$[2].name").value("Spring"))
			.andExpect(jsonPath("$[2].requirement").value("PREFERRED"))
			.andExpect(jsonPath("$[2].weight").value(4));

		this.mockMvc.perform(get("/profiles/" + this.profileId + "/technologies"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].name").value("java"))
			.andExpect(jsonPath("$[1].name").value("PHP"))
			.andExpect(jsonPath("$[2].name").value("Spring"))
			.andExpect(jsonPath("$[2].weight").value(4));
	}

	@Test
	void ordersByNameIgnoringCase() throws Exception {
		replace(this.profileId,
				"[" + item("zig", "PREFERRED", null) + "," + item("Docker", "PREFERRED", null) + ","
						+ item("aws", "PREFERRED", null) + "]")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].name").value("aws"))
			.andExpect(jsonPath("$[1].name").value("Docker"))
			.andExpect(jsonPath("$[2].name").value("zig"));
	}

	@Test
	void createsTheTechnologyWhenItDoesNotExist() throws Exception {
		assertThat(this.technologyRepository.findByNameIgnoreCase("Kotlin")).isEmpty();

		replace(this.profileId, "[" + item("Kotlin", "REQUIRED", null) + "]").andExpect(status().isOk());

		assertThat(this.technologyRepository.findByNameIgnoreCase("Kotlin")).isPresent();
		assertThat(this.technologyRepository.count()).isEqualTo(1);
	}

	@Test
	void reusesAnExistingTechnologyWithAnotherCaseAndTrimsTheName() throws Exception {
		replace(this.profileId, "[" + item("Java", "REQUIRED", null) + "]").andExpect(status().isOk());
		long javaId = this.technologyRepository.findByNameIgnoreCase("Java").orElseThrow().getId();
		long otherProfile = createProfile("Java Pleno");

		replace(otherProfile, "[" + item("  java  ", "PREFERRED", 2) + "]").andExpect(status().isOk())
			.andExpect(jsonPath("$[0].technologyId").value(javaId))
			.andExpect(jsonPath("$[0].name").value("Java"));

		assertThat(this.technologyRepository.count()).isEqualTo(1);
	}

	@Test
	void replacingKeepsTheTechnologiesThatWereAlreadyThereChangesThemAndRemovesTheRest() throws Exception {
		replace(this.profileId, "[" + item("Java", "REQUIRED", null) + "," + item("Spring", "PREFERRED", 3) + ","
				+ item("PHP", "AVOID", null) + "]")
			.andExpect(status().isOk());

		replace(this.profileId,
				"[" + item("JAVA", "PREFERRED", 7) + "," + item("Spring", "PREFERRED", 3) + ","
						+ item("Docker", "REQUIRED", null) + "]")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].name").value("Docker"))
			.andExpect(jsonPath("$[0].requirement").value("REQUIRED"))
			.andExpect(jsonPath("$[1].name").value("Java"))
			.andExpect(jsonPath("$[1].requirement").value("PREFERRED"))
			.andExpect(jsonPath("$[1].weight").value(7))
			.andExpect(jsonPath("$[2].name").value("Spring"))
			.andExpect(jsonPath("$[2].weight").value(3));

		this.mockMvc.perform(get("/profiles/" + this.profileId + "/technologies"))
			.andExpect(jsonPath("$.length()").value(3));
		assertThat(this.repository.count()).isEqualTo(3);
		// A tecnologia que saiu da lista continua cadastrada em technology
		assertThat(this.technologyRepository.findByNameIgnoreCase("PHP")).isPresent();
	}

	@Test
	void sendingTheSameListAgainChangesNothing() throws Exception {
		String body = "[" + item("Java", "REQUIRED", null) + "," + item("Spring", "PREFERRED", 3) + "]";
		replace(this.profileId, body).andExpect(status().isOk());

		replace(this.profileId, body).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].name").value("Java"))
			.andExpect(jsonPath("$[1].weight").value(3));
		assertThat(this.repository.count()).isEqualTo(2);
	}

	@Test
	void anEmptyListClearsEverything() throws Exception {
		replace(this.profileId, "[" + item("Java", "REQUIRED", null) + "]").andExpect(status().isOk());

		replace(this.profileId, "[]").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

		this.mockMvc.perform(get("/profiles/" + this.profileId + "/technologies"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
		assertThat(this.repository.count()).isZero();
	}

	@Test
	void replacingOneProfileDoesNotTouchTheOther() throws Exception {
		long otherProfile = createProfile("Go Backend");
		replace(otherProfile, "[" + item("Go", "REQUIRED", null) + "]").andExpect(status().isOk());

		replace(this.profileId, "[" + item("Java", "REQUIRED", null) + "]").andExpect(status().isOk());
		replace(this.profileId, "[]").andExpect(status().isOk());

		this.mockMvc.perform(get("/profiles/" + otherProfile + "/technologies"))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].name").value("Go"));
	}

	@Test
	void anotherUsersProfileIsNotFoundAndStaysUnchanged() throws Exception {
		long otherUser = createUser("Bia");
		LoggedInMockMvcConfiguration.loginAs(otherUser);
		long otherProfile = createProfile("Bia Java");
		replace(otherProfile, "[" + item("Java", "REQUIRED", null) + "]").andExpect(status().isOk());

		LoggedInMockMvcConfiguration.loginAs(this.userId);
		this.mockMvc.perform(get("/profiles/" + otherProfile + "/technologies")).andExpect(status().isNotFound());
		replace(otherProfile, "[" + item("Go", "AVOID", null) + "]").andExpect(status().isNotFound());

		LoggedInMockMvcConfiguration.loginAs(otherUser);
		this.mockMvc.perform(get("/profiles/" + otherProfile + "/technologies"))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].name").value("Java"));
	}

	@Test
	void getsAnEmptyListForAProfileWithoutTechnologies() throws Exception {
		this.mockMvc.perform(get("/profiles/" + this.profileId + "/technologies"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void weightDefaultsToOneAndAcceptsTheLimits() throws Exception {
		replace(this.profileId,
				"[" + item("Java", "PREFERRED", null) + "," + item("Spring", "PREFERRED", 1) + ","
						+ item("Docker", "PREFERRED", 10) + "," + item("AWS", "REQUIRED", 5) + "]")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].weight").value(5))
			.andExpect(jsonPath("$[1].weight").value(10))
			.andExpect(jsonPath("$[2].weight").value(1))
			.andExpect(jsonPath("$[3].weight").value(1));
	}

	@Test
	void rejectsWeightOutsideOneToTen() throws Exception {
		for (int weight : new int[] { 0, 11, -1 }) {
			replace(this.profileId, "[" + item("Java", "PREFERRED", weight) + "]").andExpect(status().isBadRequest());
		}
	}

	@Test
	void rejectsInvalidItems() throws Exception {
		String tooLong = "a".repeat(101);
		String[] bodies = { "[{\"name\":\"   \",\"requirement\":\"REQUIRED\"}]", "[{\"requirement\":\"REQUIRED\"}]",
				"[{\"name\":\"" + tooLong + "\",\"requirement\":\"REQUIRED\"}]", "[{\"name\":\"Java\"}]",
				"[{\"name\":\"Java\",\"requirement\":null}]", "[{\"name\":\"Java\",\"requirement\":\"MAYBE\"}]",
				"[{\"name\":\"Java\",\"requirement\":\"required\"}]", "[null]", "{}", "" };
		for (String body : bodies) {
			replace(this.profileId, body).andExpect(status().isBadRequest());
		}
	}

	@Test
	void anInvalidRequestDoesNotChangeTheCurrentList() throws Exception {
		replace(this.profileId, "[" + item("Java", "REQUIRED", null) + "]").andExpect(status().isOk());

		replace(this.profileId, "[" + item("Spring", "REQUIRED", null) + "," + item("Docker", "BOSS", null) + "]")
			.andExpect(status().isBadRequest());
		replace(this.profileId, "[" + item("Spring", "REQUIRED", null) + "," + item("spring", "AVOID", null) + "]")
			.andExpect(status().isBadRequest());

		this.mockMvc.perform(get("/profiles/" + this.profileId + "/technologies"))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].name").value("Java"));
		// Nada foi criado pela lista que falhou
		assertThat(this.technologyRepository.findByNameIgnoreCase("Spring")).isEmpty();
	}

	@Test
	void rejectsRepeatedTechnologyIgnoringCaseAndSpaces() throws Exception {
		for (String repeated : new String[] { "Java", "java", "  JAVA  " }) {
			replace(this.profileId, "[" + item("Java", "REQUIRED", null) + "," + item(repeated, "AVOID", null) + "]")
				.andExpect(status().isBadRequest());
		}
	}

	@Test
	void returnsNotFoundForUnknownProfile() throws Exception {
		this.mockMvc.perform(get("/profiles/999999/technologies")).andExpect(status().isNotFound());
		replace(999999, "[" + item("Java", "REQUIRED", null) + "]").andExpect(status().isNotFound());
		assertThat(this.technologyRepository.findByNameIgnoreCase("Java")).isEmpty();
	}

	@Test
	void deletingTheProfileDeletesItsTechnologiesButNotTheOtherProfiles() throws Exception {
		long otherProfile = createProfile("Go Backend");
		replace(this.profileId, "[" + item("Java", "REQUIRED", null) + "," + item("Go", "PREFERRED", 2) + "]")
			.andExpect(status().isOk());
		replace(otherProfile, "[" + item("Go", "REQUIRED", null) + "]").andExpect(status().isOk());

		this.mockMvc.perform(delete("/profiles/" + this.profileId)).andExpect(status().isNoContent());

		assertThat(this.repository.findByProfileId(this.profileId)).isEmpty();
		assertThat(this.repository.count()).isEqualTo(1);
		this.mockMvc.perform(get("/profiles/" + otherProfile + "/technologies"))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].name").value("Go"))
			.andExpect(jsonPath("$[0].requirement").value("REQUIRED"));
		// As tecnologias continuam cadastradas
		assertThat(this.technologyRepository.count()).isEqualTo(2);
	}

	@Test
	void deletingAProfileWithoutTechnologiesStillWorks() throws Exception {
		this.mockMvc.perform(delete("/profiles/" + this.profileId)).andExpect(status().isNoContent());
	}

	private ResultActions replace(long profileId, String body) throws Exception {
		return this.mockMvc.perform(
				put("/profiles/" + profileId + "/technologies").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static String item(String name, String requirement, Integer weight) {
		return "{\"name\":\"" + name + "\",\"requirement\":\"" + requirement + "\""
				+ ((weight != null) ? ",\"weight\":" + weight : "") + "}";
	}

	private long createUser(String name) throws Exception {
		String body = this.mockMvc
			.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return ((Number) JsonPath.read(body, "$.id")).longValue();
	}

	private long createProfile(String name) throws Exception {
		String body = this.mockMvc
			.perform(post("/profiles").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return ((Number) JsonPath.read(body, "$.id")).longValue();
	}

}
