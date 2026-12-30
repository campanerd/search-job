package br.com.searchjob.user.web;

import br.com.searchjob.support.LoggedInMockMvcConfiguration;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UserControllerTests {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository repository;

	private long id;

	@BeforeEach
	void cleanTableAndCreateUser() {
		this.repository.deleteAll();
		this.id = createUser("Ana");
		LoggedInMockMvcConfiguration.loginAs(this.id);
	}

	@Test
	void getsTheLoggedInUser() throws Exception {
		this.mockMvc.perform(get("/users/me"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(this.id))
			.andExpect(jsonPath("$.name").value("Ana"))
			.andExpect(jsonPath("$.about").isEmpty())
			.andExpect(jsonPath("$.role").value("USER"))
			.andExpect(jsonPath("$.createdAt").isString())
			.andExpect(jsonPath("$.updatedAt").isString());
	}

	@Test
	void thereIsNoUserListAndNoWayToCreateOrReadAnotherUser() throws Exception {
		long other = createUser("Bia");

		this.mockMvc.perform(get("/users")).andExpect(status().isNotFound());
		this.mockMvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Intruder\"}"))
			.andExpect(status().isNotFound());
		this.mockMvc.perform(get("/users/" + other)).andExpect(status().isNotFound());
		this.mockMvc.perform(put("/users/" + other).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
			.andExpect(status().isNotFound());
		this.mockMvc.perform(delete("/users/" + other)).andExpect(status().isNotFound());
		assertThat(this.repository.findById(other)).get().extracting(User::getName).isEqualTo("Bia");
	}

	@Test
	void updatesTheNameOfTheLoggedInUserAndTrimsIt() throws Exception {
		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"  Ana Lima  \"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(this.id))
			.andExpect(jsonPath("$.name").value("Ana Lima"));

		this.mockMvc.perform(get("/users/me")).andExpect(jsonPath("$.name").value("Ana Lima"));
	}

	@Test
	void updatesOnlyTheLoggedInUserEvenIfAnotherIdIsInTheBody() throws Exception {
		long other = createUser("Bia");

		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON)
				.content("{\"id\":" + other + ",\"name\":\"Ana Lima\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(this.id));

		assertThat(this.repository.findById(other)).get().extracting(User::getName).isEqualTo("Bia");
	}

	@Test
	void allowsChangingOnlyTheCaseOfOwnName() throws Exception {
		this.mockMvc.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"ANA\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("ANA"));
	}

	@Test
	void rejectsNameOfAnotherUserIgnoringCaseAndSpaces() throws Exception {
		createUser("Bia");

		for (String name : new String[] { "Bia", "bia", "  BIA  " }) {
			this.mockMvc
				.perform(
						put("/users/me").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
				.andExpect(status().isConflict());
		}
	}

	@Test
	void rejectsInvalidNameOnUpdate() throws Exception {
		String tooLong = "a".repeat(101);
		for (String body : new String[] { "{\"name\":\"   \"}", "{}", "{\"name\":\"" + tooLong + "\"}" }) {
			this.mockMvc.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isBadRequest());
		}
	}

	@Test
	void deletesTheLoggedInUser() throws Exception {
		this.mockMvc.perform(delete("/users/me")).andExpect(status().isNoContent());

		assertThat(this.repository.findById(this.id)).isEmpty();
		this.mockMvc.perform(get("/users/me")).andExpect(status().isNotFound());
	}

	@Test
	void aTokenOfAUserThatNoLongerExistsIsNotFound() throws Exception {
		LoggedInMockMvcConfiguration.loginAs(999999);

		this.mockMvc.perform(get("/users/me")).andExpect(status().isNotFound());
		this.mockMvc.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Ana\"}"))
			.andExpect(status().isNotFound());
		this.mockMvc.perform(delete("/users/me")).andExpect(status().isNotFound());
	}

	// about: texto livre opcional, até 4000 caracteres
	@Test
	void updatesAboutAndTrimsIt() throws Exception {
		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Ana\",\"about\":\"  Estagio em Java e Docker  \"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.about").value("Estagio em Java e Docker"));
	}

	@Test
	void keepsTheAboutWhenTheUpdateDoesNotSendIt() throws Exception {
		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Ana\",\"about\":\"Projeto de faculdade\"}"))
			.andExpect(status().isOk());

		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Ana Lima\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Ana Lima"))
			.andExpect(jsonPath("$.about").value("Projeto de faculdade"));
		this.mockMvc.perform(get("/users/me")).andExpect(jsonPath("$.about").value("Projeto de faculdade"));
	}

	@Test
	void aBlankAboutClearsIt() throws Exception {
		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Ana\",\"about\":\"Algo\"}"))
			.andExpect(status().isOk());

		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Ana\",\"about\":\"  \"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.about").isEmpty());
		this.mockMvc.perform(get("/users/me")).andExpect(jsonPath("$.about").isEmpty());
	}

	@Test
	void acceptsAboutWithExactlyTheLimitAndRejectsLonger() throws Exception {
		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Ana\",\"about\":\"" + "a".repeat(4000) + "\"}"))
			.andExpect(status().isOk());
		this.mockMvc
			.perform(put("/users/me").contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Ana\",\"about\":\"" + "a".repeat(4001) + "\"}"))
			.andExpect(status().isBadRequest());
	}

	private long createUser(String name) {
		return this.repository.save(new User(name)).getId();
	}

}
