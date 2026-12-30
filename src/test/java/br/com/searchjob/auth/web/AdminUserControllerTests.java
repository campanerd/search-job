package br.com.searchjob.auth.web;

import br.com.searchjob.auth.service.AccessTokenService;
import br.com.searchjob.auth.service.AuthRateLimits;
import br.com.searchjob.auth.service.AuthService;
import br.com.searchjob.auth.service.UserRoleService;
import br.com.searchjob.support.TestTables;
import br.com.searchjob.user.enums.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class AdminUserControllerTests {

	private static final String PASSWORD = "correct horse battery";

	private static final String IP = "10.0.0.1";

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private AuthRateLimits limits;

	@Autowired
	private AuthService auth;

	@Autowired
	private UserRoleService service;

	@Autowired
	private AccessTokenService tokens;

	@Autowired
	private JdbcTemplate jdbc;

	private MockMvc mockMvc;

	private long admin;

	private long ana;

	@BeforeEach
	void setUp() {
		this.mockMvc = MockMvcBuilders.webAppContextSetup(this.context).apply(springSecurity()).build();
		TestTables.clear(this.jdbc);
		this.admin = createUser("Davi", Role.ADMIN);
		this.ana = createUser("ana", Role.USER);
	}

	@Test
	void listsTheUsersByNameWithoutPasswords() throws Exception {
		createUser("Bia", Role.DEV);

		list(this.admin, Role.ADMIN).andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(3))
			.andExpect(jsonPath("$.items[0].name").value("ana"))
			.andExpect(jsonPath("$.items[0].email").value("ana@example.com"))
			.andExpect(jsonPath("$.items[0].role").value("USER"))
			.andExpect(jsonPath("$.items[0].createdAt").isString())
			.andExpect(jsonPath("$.items[0].passwordHash").doesNotExist())
			.andExpect(jsonPath("$.items[1].name").value("Bia"))
			.andExpect(jsonPath("$.items[2].name").value("Davi"));
	}

	@Test
	void onlyAnAdminReachesTheRoutes() throws Exception {
		this.mockMvc.perform(get("/admin/users")).andExpect(status().isUnauthorized());
		for (Role role : new Role[] { Role.USER, Role.DEV }) {
			list(this.ana, role).andExpect(status().isForbidden());
			changeRole(this.ana, role, this.ana, "ADMIN").andExpect(status().isForbidden());
		}
		assertThat(roleOf(this.ana)).isEqualTo("USER");
	}

	@Test
	void anOldAdminTokenOfADemotedUserIsRefused() throws Exception {
		// the token still says ADMIN, the database does not
		list(this.ana, Role.ADMIN).andExpect(status().isForbidden());
		changeRole(this.ana, Role.ADMIN, this.admin, "USER").andExpect(status().isForbidden());
		assertThat(roleOf(this.admin)).isEqualTo("ADMIN");
	}

	@Test
	void changingARoleEndsTheSessionsOfThatUser() throws Exception {
		AuthService.Session session = this.auth.login("ana@example.com", PASSWORD, IP);

		changeRole(this.admin, Role.ADMIN, this.ana, "DEV").andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(this.ana))
			.andExpect(jsonPath("$.role").value("DEV"));

		assertThat(roleOf(this.ana)).isEqualTo("DEV");
		assertThatExceptionOfType(ResponseStatusException.class)
			.isThrownBy(() -> this.auth.refresh(session.refreshToken(), IP));
	}

	@Test
	void theSameRoleAgainKeepsTheSession() throws Exception {
		AuthService.Session session = this.auth.login("ana@example.com", PASSWORD, IP);

		changeRole(this.admin, Role.ADMIN, this.ana, "USER").andExpect(status().isOk());

		assertThat(this.auth.refresh(session.refreshToken(), IP).accessToken()).isNotBlank();
	}

	@Test
	void refusesTheOwnRoleUnknownUsersAndInvalidRoles() throws Exception {
		changeRole(this.admin, Role.ADMIN, this.admin, "USER").andExpect(status().isConflict());
		changeRole(this.admin, Role.ADMIN, 999_999, "DEV").andExpect(status().isNotFound());
		changeRole(this.admin, Role.ADMIN, this.ana, "OWNER").andExpect(status().isBadRequest());
		this.mockMvc
			.perform(put("/admin/users/" + this.ana + "/role").contentType(MediaType.APPLICATION_JSON)
				.content("{}")
				.header(HttpHeaders.AUTHORIZATION, bearer(this.admin, Role.ADMIN)))
			.andExpect(status().isBadRequest());
		assertThat(roleOf(this.admin)).isEqualTo("ADMIN");
		assertThat(roleOf(this.ana)).isEqualTo("USER");
	}

	@Test
	void twoAdminsCannotDemoteEachOtherAtTheSameTime() throws Exception {
		for (int i = 0; i < 10; i++) {
			this.jdbc.update("UPDATE app_user SET role = 'ADMIN'");
			try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
				executor.invokeAll(List.of(demote(this.admin, this.ana), demote(this.ana, this.admin)));
			}
			assertThat(this.jdbc.queryForObject("SELECT count(*) FROM app_user WHERE role = 'ADMIN'", Integer.class))
				.isEqualTo(1);
		}
	}

	private Callable<Void> demote(long by, long target) {
		return () -> {
			this.service.changeRole(by, target, Role.USER);
			return null;
		};
	}

	private long createUser(String name, Role role) {
		this.limits.clear();
		long id = this.auth.register(name, name + "@example.com", PASSWORD, IP).getId();
		this.jdbc.update("UPDATE app_user SET role = ? WHERE id = ?", role.name(), id);
		return id;
	}

	private String roleOf(long id) {
		return this.jdbc.queryForObject("SELECT role FROM app_user WHERE id = ?", String.class, id);
	}

	private String bearer(long userId, Role role) {
		return "Bearer " + this.tokens.issue(userId, role);
	}

	private ResultActions list(long userId, Role tokenRole) throws Exception {
		return this.mockMvc.perform(get("/admin/users").header(HttpHeaders.AUTHORIZATION, bearer(userId, tokenRole)));
	}

	private ResultActions changeRole(long userId, Role tokenRole, long target, String role) throws Exception {
		return this.mockMvc.perform(put("/admin/users/" + target + "/role").contentType(MediaType.APPLICATION_JSON)
			.content("{\"role\":\"" + role + "\"}")
			.header(HttpHeaders.AUTHORIZATION, bearer(userId, tokenRole)));
	}

}
