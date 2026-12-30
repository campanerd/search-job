package br.com.searchjob.auth;

import br.com.searchjob.auth.config.SyncTokenAuthorizationManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.function.UnaryOperator;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Attacks on the API: no token, forged tokens, starting a sync without the service token
 * or the DEV role, other sites calling the API and SQL in the parameters.
 */
@SpringBootTest(properties = "auth.sync-token=" + SecurityRulesTests.SYNC_TOKEN)
class SecurityRulesTests {

	static final String SYNC_TOKEN = "security-rules-sync-token-0123456789";

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private JwtEncoder encoder;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		this.mockMvc = MockMvcBuilders.webAppContextSetup(this.context).apply(springSecurity()).build();
	}

	@Test
	void everyFeatureNeedsALogin() throws Exception {
		for (String path : new String[] { "/users/me", "/profiles", "/jobs", "/technologies", "/sync/runs", "/auth/me",
				"/users/me/skills", "/users/me/applications" }) {
			this.mockMvc.perform(get(path))
				.andExpect(status().isUnauthorized())
				.andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Bearer")));
		}
		this.mockMvc.perform(post("/users").contentType("application/json").content("{\"name\":\"Intruder\"}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void theHealthCheckAndTheApiDocsAreOpen() throws Exception {
		this.mockMvc.perform(get("/health")).andExpect(status().isOk());
		this.mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
	}

	@Test
	void aValidTokenIsAccepted() throws Exception {
		this.mockMvc.perform(get("/jobs").header(HttpHeaders.AUTHORIZATION, bearer(token(UnaryOperator.identity()))))
			.andExpect(status().isOk());
	}

	@Test
	void refusesForgedTokens() throws Exception {
		String valid = token(UnaryOperator.identity());
		String[] parts = valid.split("\\.");

		String otherKey = NimbusJwtEncoder
			.withSecretKey(new SecretKeySpec("another-secret-key-with-32-bytes!!".getBytes(StandardCharsets.UTF_8),
					"HmacSHA256"))
			.algorithm(MacAlgorithm.HS256)
			.build()
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
					claims(UnaryOperator.identity())))
			.getTokenValue();
		String changedPayload = parts[0] + "." + base64("{\"iss\":\"search-job\",\"sub\":\"2\",\"exp\":"
				+ Instant.now().plusSeconds(600).getEpochSecond() + "}") + "." + parts[2];
		String algNone = base64("{\"alg\":\"none\",\"typ\":\"JWT\"}") + "." + parts[1] + ".";
		String expired = token((claims) -> claims.issuedAt(Instant.now().minus(Duration.ofHours(2)))
			.expiresAt(Instant.now().minus(Duration.ofHours(1))));
		String otherIssuer = token((claims) -> claims.issuer("someone-else"));
		String textSubject = token((claims) -> claims.subject("admin"));

		for (String forged : new String[] { otherKey, changedPayload, algNone, expired, otherIssuer, textSubject,
				"not-a-token", valid + "x" }) {
			this.mockMvc.perform(get("/jobs").header(HttpHeaders.AUTHORIZATION, bearer(forged)))
				.andExpect(status().isUnauthorized());
		}
	}

	@Test
	void startingASyncNeedsTheServiceTokenOrADevLogin() throws Exception {
		String userToken = bearer(token(UnaryOperator.identity()));

		this.mockMvc.perform(post("/sync")).andExpect(status().isUnauthorized());
		this.mockMvc.perform(post("/sync/verify")).andExpect(status().isUnauthorized());
		this.mockMvc.perform(post("/sync").header(SyncTokenAuthorizationManager.HEADER, "wrong-token"))
			.andExpect(status().isUnauthorized());
		this.mockMvc.perform(post("/sync").header(HttpHeaders.AUTHORIZATION, userToken))
			.andExpect(status().isForbidden());

		// with the token it gets to the sync (every source is off in the tests: 409)
		this.mockMvc.perform(post("/sync").header(SyncTokenAuthorizationManager.HEADER, SYNC_TOKEN))
			.andExpect(status().isConflict());
	}

	@Test
	void aDevOrAdminLoginStartsASyncAndAUserDoesNot() throws Exception {
		for (String path : new String[] { "/sync", "/sync/verify" }) {
			// no role in the token (an old token) is a plain user
			this.mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer(token(UnaryOperator.identity()))))
				.andExpect(status().isForbidden());
			for (String role : new String[] { "USER", "user", "dev", "OWNER" }) {
				this.mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, withRole(role)))
					.andExpect(status().isForbidden());
			}
			// DEV and ADMIN get to the sync (every source is off in the tests: 409)
			for (String role : new String[] { "DEV", "ADMIN" }) {
				this.mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, withRole(role)))
					.andExpect(status().isConflict());
			}
		}
	}

	@Test
	void theRoleCannotBeChangedWithoutTheKey() throws Exception {
		String user = token((claims) -> claims.claim("role", "USER"));
		String[] parts = user.split("\\.");
		String promoted = parts[0] + "." + base64("{\"iss\":\"search-job\",\"sub\":\"1\",\"role\":\"ADMIN\",\"exp\":"
				+ Instant.now().plusSeconds(600).getEpochSecond() + "}") + "." + parts[2];

		this.mockMvc.perform(post("/sync").header(HttpHeaders.AUTHORIZATION, bearer(promoted)))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void sendsTheSecurityHeaders() throws Exception {
		this.mockMvc.perform(get("/health"))
			.andExpect(header().string("X-Content-Type-Options", "nosniff"))
			.andExpect(header().string("X-Frame-Options", "DENY"))
			.andExpect(header().string("Referrer-Policy", "no-referrer"))
			.andExpect(header().string("Content-Security-Policy", "frame-ancestors 'none'"))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
	}

	@Test
	void otherSitesCannotCallTheApiFromTheBrowser() throws Exception {
		this.mockMvc
			.perform(options("/auth/login").header(HttpHeaders.ORIGIN, "https://evil.example")
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
		this.mockMvc.perform(get("/health").header(HttpHeaders.ORIGIN, "https://evil.example"))
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	@Test
	void sqlInTheParametersIsOnlyText() throws Exception {
		String userToken = bearer(token(UnaryOperator.identity()));

		this.mockMvc
			.perform(get("/jobs").param("title", "' OR 1=1; DROP TABLE job; --")
				.header(HttpHeaders.AUTHORIZATION, userToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items").isEmpty());
		this.mockMvc.perform(get("/profiles/1 OR 1=1").header(HttpHeaders.AUTHORIZATION, userToken))
			.andExpect(status().isBadRequest());
		// the table is still there
		this.mockMvc.perform(get("/jobs").header(HttpHeaders.AUTHORIZATION, userToken)).andExpect(status().isOk());
	}

	private String withRole(String role) {
		return bearer(token((claims) -> claims.claim("role", role)));
	}

	private String token(UnaryOperator<JwtClaimsSet.Builder> change) {
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
		return this.encoder.encode(JwtEncoderParameters.from(header, claims(change))).getTokenValue();
	}

	private static JwtClaimsSet claims(UnaryOperator<JwtClaimsSet.Builder> change) {
		Instant now = Instant.now();
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
			.issuer("search-job")
			.subject("1")
			.issuedAt(now)
			.expiresAt(now.plusSeconds(600));
		return change.apply(claims).build();
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}

	private static String base64(String json) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

}
