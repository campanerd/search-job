package br.com.searchjob.auth.web;

import br.com.searchjob.auth.model.RefreshToken;
import br.com.searchjob.auth.repository.RefreshTokenRepository;
import br.com.searchjob.auth.service.AuthRateLimits;
import br.com.searchjob.support.TestTables;
import br.com.searchjob.user.enums.Role;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class AuthControllerTests {

	private static final String PASSWORD = "correct horse battery";

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private AuthRateLimits limits;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private UserRepository users;

	@Autowired
	private RefreshTokenRepository refreshTokens;

	// built here, without the logged-in default of the other tests
	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		this.mockMvc = MockMvcBuilders.webAppContextSetup(this.context).apply(springSecurity()).build();
		this.limits.clear();
		TestTables.clear(this.jdbc);
	}

	@Test
	void registersWithANormalizedEmailAndNeverReturnsOrStoresThePassword() throws Exception {
		register("  Davi  ", "Davi@Example.COM", PASSWORD).andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.name").value("Davi"))
			.andExpect(jsonPath("$.email").value("davi@example.com"))
			.andExpect(jsonPath("$.password").doesNotExist())
			.andExpect(jsonPath("$.passwordHash").doesNotExist());

		User user = this.users.findByEmailIgnoreCase("davi@example.com").orElseThrow();
		assertThat(user.getPasswordHash()).startsWith("$2").doesNotContain(PASSWORD);
	}

	@Test
	void theResetByEmailIsOffWithoutAMailServer() throws Exception {
		this.mockMvc.perform(get("/auth/options"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.passwordReset").value(false));
		this.mockMvc
			.perform(post("/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"ana@example.com\"}"))
			.andExpect(status().isServiceUnavailable());
	}

	@Test
	void rejectsWeakOrInvalidRegistrations() throws Exception {
		register("Ana", "ana@example.com", "short pass1").andExpect(status().isBadRequest());
		register("Ana", "ana@example.com", "a".repeat(73)).andExpect(status().isBadRequest());
		// 40 characters but 80 bytes: BCrypt would ignore everything after byte 72
		register("Ana", "ana@example.com", "é".repeat(40)).andExpect(status().isBadRequest());
		register("Ana", "not-an-email", PASSWORD).andExpect(status().isBadRequest());
		register("   ", "ana@example.com", PASSWORD).andExpect(status().isBadRequest());
		register("Ana", "ana.long.address@example.com", "ANA.LONG.ADDRESS@example.com")
			.andExpect(status().isBadRequest());

		assertThat(this.users.count()).isZero();
	}

	@Test
	void rejectsAnEmailOrNameAlreadyInUseIgnoringCase() throws Exception {
		register("Davi", "davi@example.com", PASSWORD).andExpect(status().isCreated());

		register("Other", "DAVI@example.com", PASSWORD).andExpect(status().isConflict());
		register("davi", "other@example.com", PASSWORD).andExpect(status().isConflict());
	}

	@Test
	void logsInWithAShortAccessTokenAndTheRefreshTokenOnlyInAStrictHttpOnlyCookie() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);

		MvcResult result = login("DAVI@example.com", PASSWORD).andExpect(status().isOk())
			.andExpect(jsonPath("$.accessToken").isString())
			.andExpect(jsonPath("$.tokenType").value("Bearer"))
			.andExpect(jsonPath("$.expiresIn").value(900))
			.andExpect(jsonPath("$.refreshToken").doesNotExist())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
			.andReturn();

		String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
		assertThat(setCookie).startsWith(AuthController.REFRESH_COOKIE + "=")
			.contains("HttpOnly", "SameSite=Strict", "Path=/auth", "Max-Age=2592000");
		// only the hash is stored
		String raw = refreshCookie(result).getValue();
		assertThat(this.refreshTokens.findAll()).singleElement()
			.satisfies((token) -> assertThat(token.getTokenHash()).isEqualTo(sha256(raw)).isNotEqualTo(raw));
	}

	@Test
	void theAccessTokenOpensTheProtectedEndpoints() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);
		String accessToken = accessToken(login("davi@example.com", PASSWORD).andReturn());

		this.mockMvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Davi"))
			.andExpect(jsonPath("$.email").value("davi@example.com"));
		this.mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Davi"))
			// only /auth/me shows the e-mail
			.andExpect(jsonPath("$.email").doesNotExist());
	}

	@Test
	void aWrongPasswordAndAnUnknownEmailGetTheSameAnswer() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);

		MvcResult wrongPassword = login("davi@example.com", "wrong password!!").andExpect(status().isUnauthorized())
			.andReturn();
		MvcResult unknownEmail = login("nobody@example.com", PASSWORD).andExpect(status().isUnauthorized()).andReturn();

		assertThat(wrongPassword.getResponse().getContentAsString())
			.isEqualTo(unknownEmail.getResponse().getContentAsString());
		assertThat(wrongPassword.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
		assertThat(unknownEmail.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
	}

	@Test
	void anInjectionInTheLoginIsJustAWrongLogin() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);

		login("' OR '1'='1", "' OR '1'='1").andExpect(status().isUnauthorized());
		login("davi@example.com' --", "anything at all").andExpect(status().isUnauthorized());
	}

	@Test
	void usersCreatedBeforeLoginCannotLogIn() throws Exception {
		this.users.save(new User("Old user"));

		login("old user", PASSWORD).andExpect(status().isUnauthorized());
	}

	@Test
	void refreshRotatesTheTokenAndAReusedTokenEndsTheWholeSession() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);
		Cookie first = refreshCookie(login("davi@example.com", PASSWORD).andReturn());

		MvcResult refreshed = refresh(first).andExpect(status().isOk())
			.andExpect(jsonPath("$.accessToken").isString())
			.andReturn();
		Cookie second = refreshCookie(refreshed);
		assertThat(second.getValue()).isNotEqualTo(first.getValue());

		// the first token again: someone kept a copy, so the session ends for everybody
		refresh(first).andExpect(status().isUnauthorized());
		refresh(second).andExpect(status().isUnauthorized());
		assertThat(this.refreshTokens.findAll()).allMatch(RefreshToken::isRevoked);
	}

	@Test
	void refreshNeedsAKnownValidCookie() throws Exception {
		this.mockMvc.perform(post("/auth/refresh")).andExpect(status().isUnauthorized());
		refresh(new Cookie(AuthController.REFRESH_COOKIE, "made-up-token")).andExpect(status().isUnauthorized());
		refresh(new Cookie(AuthController.REFRESH_COOKIE, "x".repeat(5000))).andExpect(status().isUnauthorized());
	}

	@Test
	void anExpiredRefreshTokenIsRefused() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);
		Long userId = this.users.findByEmailIgnoreCase("davi@example.com").orElseThrow().getId();
		this.refreshTokens
			.save(new RefreshToken(userId, sha256("old-token"), "family-1", LocalDateTime.now().minusMinutes(1)));

		refresh(new Cookie(AuthController.REFRESH_COOKIE, "old-token")).andExpect(status().isUnauthorized());
	}

	@Test
	void logoutRevokesTheSessionAndErasesTheCookie() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);
		Cookie cookie = refreshCookie(login("davi@example.com", PASSWORD).andReturn());

		this.mockMvc.perform(post("/auth/logout").cookie(cookie))
			.andExpect(status().isNoContent())
			.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));

		refresh(cookie).andExpect(status().isUnauthorized());
		// logging out without a cookie still works
		this.mockMvc.perform(post("/auth/logout")).andExpect(status().isNoContent());
	}

	@Test
	void blocksGuessingThePasswordOfOneAccount() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);
		for (int attempt = 1; attempt <= 5; attempt++) {
			login("davi@example.com", "wrong password " + attempt).andExpect(status().isUnauthorized());
		}

		login("davi@example.com", "wrong password 6").andExpect(status().isTooManyRequests())
			.andExpect(header().exists(HttpHeaders.RETRY_AFTER));
		// even the right password waits until the window ends
		login("DAVI@example.com", PASSWORD).andExpect(status().isTooManyRequests());
	}

	@Test
	void aSuccessfulLoginForgetsTheWrongAttempts() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);
		for (int attempt = 1; attempt <= 4; attempt++) {
			login("davi@example.com", "wrong password " + attempt).andExpect(status().isUnauthorized());
		}
		login("davi@example.com", PASSWORD).andExpect(status().isOk());

		for (int attempt = 1; attempt <= 5; attempt++) {
			login("davi@example.com", "wrong password " + attempt).andExpect(status().isUnauthorized());
		}
	}

	@Test
	void blocksFloodsFromOneIp() throws Exception {
		for (int attempt = 1; attempt <= 20; attempt++) {
			login("person" + attempt + "@example.com", PASSWORD).andExpect(status().isUnauthorized());
		}
		login("person21@example.com", PASSWORD).andExpect(status().isTooManyRequests());

		for (int attempt = 1; attempt <= 5; attempt++) {
			register("Person " + attempt, "new" + attempt + "@example.com", PASSWORD).andExpect(status().isCreated());
		}
		register("Person 6", "new6@example.com", PASSWORD).andExpect(status().isTooManyRequests());
	}

	@Test
	void everyNewAccountIsAUserAndTheSignUpIgnoresARoleInTheBody() throws Exception {
		String body = "{\"name\":\"Davi\",\"email\":\"davi@example.com\",\"password\":" + json(PASSWORD)
				+ ",\"role\":\"ADMIN\"}";
		this.mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.role").value("USER"));

		assertThat(this.users.findByEmailIgnoreCase("davi@example.com").orElseThrow().getRole()).isEqualTo(Role.USER);
		String token = accessToken(login("davi@example.com", PASSWORD).andReturn());
		assertThat(claim(token, "role")).isEqualTo("USER");
		this.mockMvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("USER"));
		this.mockMvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("USER"));
	}

	@Test
	void theAccessTokenCarriesTheRoleAndARefreshPicksUpAChangedRole() throws Exception {
		register("Davi", "davi@example.com", PASSWORD);
		MvcResult first = login("davi@example.com", PASSWORD).andReturn();
		assertThat(claim(accessToken(first), "role")).isEqualTo("USER");
		this.mockMvc.perform(post("/sync").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(first)))
			.andExpect(status().isForbidden());

		// promoted by hand in the database: the token in use does not change, the next
		// one does
		this.jdbc.update("UPDATE app_user SET role = 'DEV' WHERE email = 'davi@example.com'");
		this.mockMvc.perform(post("/sync").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(first)))
			.andExpect(status().isForbidden());

		String refreshed = accessToken(refresh(refreshCookie(first)).andExpect(status().isOk()).andReturn());
		assertThat(claim(refreshed, "role")).isEqualTo("DEV");
		// a DEV gets to the sync (every source is off in the tests: 409)
		this.mockMvc.perform(post("/sync").header(HttpHeaders.AUTHORIZATION, "Bearer " + refreshed))
			.andExpect(status().isConflict());
		assertThat(claim(accessToken(login("davi@example.com", PASSWORD).andReturn()), "role")).isEqualTo("DEV");
	}

	private ResultActions register(String name, String email, String password) throws Exception {
		String body = "{\"name\":" + json(name) + ",\"email\":" + json(email) + ",\"password\":" + json(password) + "}";
		return this.mockMvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions login(String email, String password) throws Exception {
		String body = "{\"email\":" + json(email) + ",\"password\":" + json(password) + "}";
		return this.mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions refresh(Cookie cookie) throws Exception {
		return this.mockMvc.perform(post("/auth/refresh").cookie(cookie));
	}

	private static Cookie refreshCookie(MvcResult result) {
		Cookie cookie = result.getResponse().getCookie(AuthController.REFRESH_COOKIE);
		assertThat(cookie).isNotNull();
		return new Cookie(cookie.getName(), cookie.getValue());
	}

	private static String claim(String token, String name) {
		String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
		return JsonPath.read(payload, "$." + name);
	}

	private static String accessToken(MvcResult result) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
	}

	private static String json(String value) {
		return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	private static String sha256(String value) throws Exception {
		byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		return HexFormat.of().formatHex(digest);
	}

}
