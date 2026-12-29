package br.com.searchjob.auth.web;

import br.com.searchjob.auth.service.AuthRateLimits;
import br.com.searchjob.auth.service.AuthService;
import br.com.searchjob.support.TestTables;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Google login against a local server that publishes an invented key. */
@SpringBootTest(properties = "auth.google.client-id=rumo-test-client")
class GoogleLoginControllerTests {

	private static final String PASSWORD = "correct horse battery";

	private static final String IP = "10.0.0.1";

	private static final RSAKey KEY = newKey();

	private static final HttpServer SERVER = startServer();

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private AuthRateLimits limits;

	@Autowired
	private AuthService auth;

	@Autowired
	private UserRepository users;

	@Autowired
	private JdbcTemplate jdbc;

	private MockMvc mockMvc;

	@DynamicPropertySource
	static void googleKeys(DynamicPropertyRegistry registry) {
		registry.add("auth.google.jwk-set-uri", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort() + "/certs");
	}

	@AfterAll
	static void stopServer() {
		SERVER.stop(0);
	}

	@BeforeEach
	void setUp() {
		this.mockMvc = MockMvcBuilders.webAppContextSetup(this.context).apply(springSecurity()).build();
		this.limits.clear();
		TestTables.clear(this.jdbc);
	}

	@Test
	void theFirstLoginCreatesTheAccountAndTheNextOnesUseIt() throws Exception {
		google(token(UnaryOperator.identity())).andExpect(status().isOk())
			.andExpect(jsonPath("$.accessToken").isString())
			.andExpect(jsonPath("$.tokenType").value("Bearer"))
			.andExpect(jsonPath("$.passwordRemoved").value(false))
			.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
			.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")));
		// the e-mail of the Google account changed: the subject still finds the user
		google(token((claims) -> claims.claim("email", "new@gmail.com"))).andExpect(status().isOk());

		assertThat(this.users.findAll()).singleElement().satisfies((user) -> {
			assertThat(user.getName()).isEqualTo("Ana Souza");
			assertThat(user.getEmail()).isEqualTo("ana@gmail.com");
			assertThat(user.getPasswordHash()).isNull();
			assertThat(user.isEmailVerified()).isTrue();
		});
		// without a password, the password login never works
		assertRefused(() -> this.auth.login("ana@gmail.com", PASSWORD, IP));
	}

	@Test
	void aRepeatedNameGetsANumber() throws Exception {
		this.auth.register("ana souza", "other@example.com", PASSWORD, IP);

		google(token(UnaryOperator.identity())).andExpect(status().isOk());

		assertThat(this.users.findByEmailIgnoreCase("ana@gmail.com").orElseThrow().getName()).isEqualTo("Ana Souza 2");
	}

	@Test
	void linkingAnAccountNobodyProvedRemovesItsPasswordAndSessions() throws Exception {
		// someone signed up with the e-mail of Ana before she arrived
		this.auth.register("Intruder", "ana@gmail.com", PASSWORD, IP);
		AuthService.Session intruder = this.auth.login("ana@gmail.com", PASSWORD, IP);

		google(token(UnaryOperator.identity())).andExpect(status().isOk())
			.andExpect(jsonPath("$.passwordRemoved").value(true));

		assertRefused(() -> this.auth.login("ana@gmail.com", PASSWORD, IP));
		assertRefused(() -> this.auth.refresh(intruder.refreshToken(), IP));
		assertThat(this.users.count()).isEqualTo(1);
	}

	@Test
	void linkingAProvedAccountKeepsThePassword() throws Exception {
		User ana = this.auth.register("Ana", "ana@gmail.com", PASSWORD, IP);
		this.jdbc.update("UPDATE app_user SET email_verified = TRUE WHERE id = ?", ana.getId());

		google(token(UnaryOperator.identity())).andExpect(status().isOk())
			.andExpect(jsonPath("$.passwordRemoved").value(false));

		assertThat(this.auth.login("ana@gmail.com", PASSWORD, IP).accessToken()).isNotBlank();
	}

	@Test
	void aMailboxGoogleDoesNotRunIsNotLinkedToAnExistingAccount() throws Exception {
		this.auth.register("Ana", "ana@example.com", PASSWORD, IP);

		google(token((claims) -> claims.claim("email", "ana@example.com"))).andExpect(status().isConflict());
		assertThat(this.auth.login("ana@example.com", PASSWORD, IP).accessToken()).isNotBlank();

		// a Workspace domain is run by Google
		google(token((claims) -> claims.claim("email", "ana@example.com").claim("hd", "example.com")))
			.andExpect(status().isOk());
	}

	@Test
	void anotherGoogleAccountWithTheSameEmailIsRefused() throws Exception {
		google(token(UnaryOperator.identity())).andExpect(status().isOk());

		google(token((claims) -> claims.subject("another-subject"))).andExpect(status().isConflict());
	}

	@Test
	void refusesTokensThatAreNotFromGoogleForThisApp() throws Exception {
		Instant now = Instant.now();
		String valid = token(UnaryOperator.identity());
		String[] refused = { "not-a-token", valid + "x", sign(newKey(), claims().build()),
				token((claims) -> claims.audience("another-app")),
				token((claims) -> claims.issuer("https://evil.test")),
				token((claims) -> claims.expirationTime(Date.from(now.minusSeconds(600)))),
				token((claims) -> claims.expirationTime(null)),
				token((claims) -> claims.claim("email_verified", false)),
				token((claims) -> claims.claim("email_verified", null)), token((claims) -> claims.claim("email", null)),
				token((claims) -> claims.subject(null)) };
		for (String credential : refused) {
			this.limits.clear();
			google(credential).andExpect(status().isUnauthorized());
		}
		google("").andExpect(status().isBadRequest());
		google("a".repeat(5000)).andExpect(status().isBadRequest());
		assertThat(this.users.count()).isZero();
	}

	@Test
	void limitsTheAttemptsPerIp() throws Exception {
		for (int i = 0; i < 20; i++) {
			google("not-a-token").andExpect(status().isUnauthorized());
		}
		google("not-a-token").andExpect(status().isTooManyRequests());
	}

	@Test
	void theOptionsBringTheClientId() throws Exception {
		this.mockMvc.perform(get("/auth/options"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.googleClientId").value("rumo-test-client"));
	}

	private void assertRefused(Runnable action) {
		assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(action::run)
			.satisfies((ex) -> assertThat(ex.getStatusCode().value()).isEqualTo(401));
	}

	private ResultActions google(String credential) throws Exception {
		return this.mockMvc.perform(post("/auth/google").contentType(MediaType.APPLICATION_JSON)
			.content("{\"credential\":\"" + credential + "\"}"));
	}

	private static String token(UnaryOperator<JWTClaimsSet.Builder> change) throws JOSEException {
		return sign(KEY, change.apply(claims()).build());
	}

	private static JWTClaimsSet.Builder claims() {
		Instant now = Instant.now();
		return new JWTClaimsSet.Builder().issuer("https://accounts.google.com")
			.audience("rumo-test-client")
			.subject("google-subject-1")
			.claim("email", "Ana@Gmail.com")
			.claim("email_verified", true)
			.claim("name", "Ana Souza")
			.issueTime(Date.from(now))
			.expirationTime(Date.from(now.plusSeconds(3600)));
	}

	// every key has the same id, so a forged token points to the real key
	private static String sign(RSAKey key, JWTClaimsSet claims) throws JOSEException {
		SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test-key").build(), claims);
		jwt.sign(new RSASSASigner(key));
		return jwt.serialize();
	}

	private static RSAKey newKey() {
		try {
			return new RSAKeyGenerator(2048).keyID("test-key").generate();
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static HttpServer startServer() {
		try {
			byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/certs", (exchange) -> {
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
			return server;
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
