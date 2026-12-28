package br.com.searchjob.user.web;

import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import br.com.searchjob.user.repository.UserSkillRepository;
import br.com.searchjob.support.LoggedInMockMvcConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UserSkillControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserSkillRepository repository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private long userId;

	@BeforeEach
	void cleanTablesAndCreateUser() throws Exception {
		cleanTables();
		this.userId = createUser("Davi");
	}

	// Deixa as tabelas vazias para as outras classes de teste (o banco é
	// compartilhado e a user_skill tem chave estrangeira)
	@AfterEach
	void cleanTables() {
		this.repository.deleteAll();
		this.technologyRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	@Test
	void replacesTheListAndReturnsTheSavedSkillsOrderedByName() throws Exception {
		String body = "[" + item("Spring", "INTERMEDIATE") + "," + item("java", "ADVANCED") + ","
				+ item("PHP", "STUDYING") + "]";

		replace(this.userId, body).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].name").value("java"))
			.andExpect(jsonPath("$[0].level").value("ADVANCED"))
			.andExpect(jsonPath("$[0].technologyId").isNumber())
			.andExpect(jsonPath("$[1].name").value("PHP"))
			.andExpect(jsonPath("$[1].level").value("STUDYING"))
			.andExpect(jsonPath("$[2].name").value("Spring"))
			.andExpect(jsonPath("$[2].level").value("INTERMEDIATE"));

		this.mockMvc.perform(get("/users/me/skills").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].name").value("java"))
			.andExpect(jsonPath("$[1].name").value("PHP"))
			.andExpect(jsonPath("$[2].name").value("Spring"));
	}

	@Test
	void acceptsEveryLevel() throws Exception {
		replace(this.userId,
				"[" + item("A", "STUDYING") + "," + item("B", "BASIC") + "," + item("C", "INTERMEDIATE") + ","
						+ item("D", "ADVANCED") + "]")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].level").value("STUDYING"))
			.andExpect(jsonPath("$[1].level").value("BASIC"))
			.andExpect(jsonPath("$[2].level").value("INTERMEDIATE"))
			.andExpect(jsonPath("$[3].level").value("ADVANCED"));
	}

	@Test
	void getsAnEmptyListForAUserWithoutSkills() throws Exception {
		this.mockMvc.perform(get("/users/me/skills").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void createsTheTechnologyWhenItDoesNotExist() throws Exception {
		assertThat(this.technologyRepository.findByNameIgnoreCase("Kotlin")).isEmpty();

		replace(this.userId, "[" + item("Kotlin", "BASIC") + "]").andExpect(status().isOk());

		assertThat(this.technologyRepository.findByNameIgnoreCase("Kotlin")).isPresent();
		assertThat(this.technologyRepository.count()).isEqualTo(1);
	}

	@Test
	void reusesAnExistingTechnologyWithAnotherCaseAndTrimsTheName() throws Exception {
		replace(this.userId, "[" + item("Java", "BASIC") + "]").andExpect(status().isOk());
		long javaId = this.technologyRepository.findByNameIgnoreCase("Java").orElseThrow().getId();
		long otherUser = createUser("Ana");

		replace(otherUser, "[" + item("  java  ", "ADVANCED") + "]").andExpect(status().isOk())
			.andExpect(jsonPath("$[0].technologyId").value(javaId))
			.andExpect(jsonPath("$[0].name").value("Java"));

		assertThat(this.technologyRepository.count()).isEqualTo(1);
	}

	@Test
	void replacingKeepsTheSkillsThatWereAlreadyThereChangesTheirLevelAndRemovesTheRest() throws Exception {
		replace(this.userId, "[" + item("Java", "BASIC") + "," + item("Spring", "INTERMEDIATE") + ","
				+ item("PHP", "STUDYING") + "]")
			.andExpect(status().isOk());
		long createdBefore = this.repository.findByUserId(this.userId)
			.stream()
			.filter((skill) -> skill.getLevel().name().equals("BASIC"))
			.findFirst()
			.orElseThrow()
			.getId();

		replace(this.userId,
				"[" + item("JAVA", "ADVANCED") + "," + item("Spring", "INTERMEDIATE") + "," + item("Docker", "STUDYING")
						+ "]")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].name").value("Docker"))
			.andExpect(jsonPath("$[0].level").value("STUDYING"))
			.andExpect(jsonPath("$[1].name").value("Java"))
			.andExpect(jsonPath("$[1].level").value("ADVANCED"))
			.andExpect(jsonPath("$[2].name").value("Spring"))
			.andExpect(jsonPath("$[2].level").value("INTERMEDIATE"));

		assertThat(this.repository.count()).isEqualTo(3);
		// O Java já existia: a mesma linha mudou de nível, não foi apagada e recriada
		assertThat(this.repository.findById(createdBefore)).isPresent();
		assertThat(this.repository.findById(createdBefore).orElseThrow().getLevel().name()).isEqualTo("ADVANCED");
		// A tecnologia que saiu da lista continua cadastrada em technology
		assertThat(this.technologyRepository.findByNameIgnoreCase("PHP")).isPresent();
	}

	@Test
	void sendingTheSameListAgainChangesNothing() throws Exception {
		String body = "[" + item("Java", "BASIC") + "," + item("Spring", "ADVANCED") + "]";
		replace(this.userId, body).andExpect(status().isOk());

		replace(this.userId, body).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].name").value("Java"))
			.andExpect(jsonPath("$[1].level").value("ADVANCED"));
		assertThat(this.repository.count()).isEqualTo(2);
	}

	@Test
	void anEmptyListClearsEverything() throws Exception {
		replace(this.userId, "[" + item("Java", "BASIC") + "]").andExpect(status().isOk());

		replace(this.userId, "[]").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

		this.mockMvc.perform(get("/users/me/skills").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(0));
		assertThat(this.repository.count()).isZero();
	}

	@Test
	void replacingOneUserDoesNotTouchTheOther() throws Exception {
		long otherUser = createUser("Ana");
		replace(otherUser, "[" + item("Go", "INTERMEDIATE") + "]").andExpect(status().isOk());

		replace(this.userId, "[" + item("Java", "BASIC") + "]").andExpect(status().isOk());
		replace(this.userId, "[]").andExpect(status().isOk());

		this.mockMvc.perform(get("/users/me/skills").with(LoggedInMockMvcConfiguration.as(otherUser)))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].name").value("Go"));
	}

	@Test
	void rejectsInvalidItems() throws Exception {
		String tooLong = "a".repeat(101);
		String[] bodies = { "[{\"name\":\"   \",\"level\":\"BASIC\"}]", "[{\"level\":\"BASIC\"}]",
				"[{\"name\":\"" + tooLong + "\",\"level\":\"BASIC\"}]", "[{\"name\":\"Java\"}]",
				"[{\"name\":\"Java\",\"level\":null}]", "[{\"name\":\"Java\",\"level\":\"GURU\"}]",
				"[{\"name\":\"Java\",\"level\":\"basic\"}]", "[null]", "{}", "" };
		for (String body : bodies) {
			replace(this.userId, body).andExpect(status().isBadRequest());
		}
	}

	@Test
	void rejectsRepeatedTechnologyIgnoringCaseAndSpaces() throws Exception {
		for (String repeated : new String[] { "Java", "java", "  JAVA  " }) {
			replace(this.userId, "[" + item("Java", "BASIC") + "," + item(repeated, "ADVANCED") + "]")
				.andExpect(status().isBadRequest());
		}
	}

	@Test
	void anInvalidRequestDoesNotChangeTheCurrentListNorCreateTechnologies() throws Exception {
		replace(this.userId, "[" + item("Java", "BASIC") + "]").andExpect(status().isOk());

		replace(this.userId, "[" + item("Spring", "BASIC") + "," + item("Docker", "GURU") + "]")
			.andExpect(status().isBadRequest());
		replace(this.userId, "[" + item("Spring", "BASIC") + "," + item("spring", "ADVANCED") + "]")
			.andExpect(status().isBadRequest());

		this.mockMvc.perform(get("/users/me/skills").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].name").value("Java"));
		assertThat(this.technologyRepository.findByNameIgnoreCase("Spring")).isEmpty();
	}

	@Test
	void acceptsExactly200SkillsAndRejectsMore() throws Exception {
		replace(this.userId, list(200)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(200));

		replace(this.userId, list(201)).andExpect(status().isBadRequest());
		// A lista que falhou não mudou nada
		assertThat(this.repository.count()).isEqualTo(200);
	}

	@Test
	void returnsNotFoundForUnknownUser() throws Exception {
		this.mockMvc.perform(get("/users/me/skills").with(LoggedInMockMvcConfiguration.as(999999)))
			.andExpect(status().isNotFound());
		replace(999999, "[" + item("Java", "BASIC") + "]").andExpect(status().isNotFound());
		assertThat(this.technologyRepository.findByNameIgnoreCase("Java")).isEmpty();
	}

	@Test
	void theDatabaseAllowsOnlyOneSkillPerUserAndTechnology() {
		long technologyId = this.technologyRepository.save(new Technology("Java")).getId();
		String sql = "INSERT INTO user_skill (user_id, technology_id, level, created_at) VALUES (?, ?, 'BASIC', CURRENT_TIMESTAMP)";
		this.jdbcTemplate.update(sql, this.userId, technologyId);

		assertThatThrownBy(() -> this.jdbcTemplate.update(sql, this.userId, technologyId))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void deletingTheUserDeletesItsSkillsButNotTheOtherUsersNorTheTechnologies() throws Exception {
		long otherUser = createUser("Ana");
		replace(this.userId, "[" + item("Java", "BASIC") + "," + item("Go", "ADVANCED") + "]")
			.andExpect(status().isOk());
		replace(otherUser, "[" + item("Go", "INTERMEDIATE") + "]").andExpect(status().isOk());

		this.mockMvc.perform(delete("/users/me").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNoContent());

		assertThat(this.repository.findByUserId(this.userId)).isEmpty();
		assertThat(this.repository.count()).isEqualTo(1);
		this.mockMvc.perform(get("/users/me/skills").with(LoggedInMockMvcConfiguration.as(otherUser)))
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].name").value("Go"))
			.andExpect(jsonPath("$[0].level").value("INTERMEDIATE"));
		assertThat(this.technologyRepository.count()).isEqualTo(2);
	}

	@Test
	void deletingAUserWithoutSkillsStillWorks() throws Exception {
		this.mockMvc.perform(delete("/users/me").with(LoggedInMockMvcConfiguration.as(this.userId)))
			.andExpect(status().isNoContent());
	}

	private ResultActions replace(long userId, String body) throws Exception {
		return this.mockMvc.perform(put("/users/me/skills").with(LoggedInMockMvcConfiguration.as(userId))
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private static String list(int size) {
		return IntStream.rangeClosed(1, size)
			.mapToObj((n) -> item("Tech" + n, "BASIC"))
			.collect(Collectors.joining(",", "[", "]"));
	}

	private static String item(String name, String level) {
		return "{\"name\":\"" + name + "\",\"level\":\"" + level + "\"}";
	}

	private long createUser(String name) {
		return this.userRepository.save(new User(name)).getId();
	}

}
