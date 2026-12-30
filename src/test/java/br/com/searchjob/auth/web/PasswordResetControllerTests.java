package br.com.searchjob.auth.web;

import br.com.searchjob.auth.service.AuthRateLimits;
import br.com.searchjob.auth.service.AuthService;
import br.com.searchjob.support.TestTables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Forgot my password" with an SMTP server that only keeps the messages in memory. */
@SpringBootTest(properties = { "auth.password-reset.from=rumo@example.com",
		"auth.password-reset.public-url=https://rumo.example.com/" })
class PasswordResetControllerTests {

	private static final String PASSWORD = "correct horse battery";

	private static final String NEW_PASSWORD = "another horse battery";

	private static final String LINK = "https://rumo.example.com/nova-senha#token=";

	private static final String IP = "10.0.0.1";

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private AuthRateLimits limits;

	@Autowired
	private AuthService auth;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MailBox mailBox;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		this.mockMvc = MockMvcBuilders.webAppContextSetup(this.context).apply(springSecurity()).build();
		this.limits.clear();
		this.mailBox.reset();
		TestTables.clear(this.jdbc);
		this.auth.register("Ana", "ana@example.com", PASSWORD, IP);
	}

	@Test
	void theLinkChangesThePasswordOnceAndEndsEverySession() throws Exception {
		AuthService.Session session = this.auth.login("ana@example.com", PASSWORD, IP);

		forgot("Ana@Example.com").andExpect(status().isAccepted()).andExpect(content().string(""));
		SimpleMailMessage message = this.mailBox.next();
		assertThat(message.getTo()).containsExactly("ana@example.com");
		assertThat(message.getFrom()).isEqualTo("rumo@example.com");
		assertThat(message.getText()).contains("30 minutos").doesNotContain("Ana");
		String token = tokenOf(message);
		// only the hash is stored
		assertThat(this.jdbc.queryForList("SELECT token_hash FROM password_reset_token", String.class)).singleElement()
			.isNotEqualTo(token)
			.asString()
			.hasSize(64);

		reset(token, NEW_PASSWORD).andExpect(status().isNoContent());

		assertThat(this.auth.login("ana@example.com", NEW_PASSWORD, IP).accessToken()).isNotBlank();
		assertRefused(() -> this.auth.login("ana@example.com", PASSWORD, IP));
		assertRefused(() -> this.auth.refresh(session.refreshToken(), IP));
		reset(token, "third horse battery").andExpect(status().isBadRequest());
	}

	@Test
	void anUnknownEmailGetsTheSameAnswerAndNoMessage() throws Exception {
		forgot("nobody@example.com").andExpect(status().isAccepted()).andExpect(content().string(""));
		// the messages go out one at a time: when this one arrives, the other was handled
		forgot("ana@example.com").andExpect(status().isAccepted()).andExpect(content().string(""));

		assertThat(this.mailBox.next().getTo()).containsExactly("ana@example.com");
		assertThat(this.mailBox.isEmpty()).isTrue();
	}

	@Test
	void aNewLinkReplacesThePreviousOne() throws Exception {
		forgot("ana@example.com");
		String first = tokenOf(this.mailBox.next());
		forgot("ana@example.com");
		String second = tokenOf(this.mailBox.next());

		reset(first, NEW_PASSWORD).andExpect(status().isBadRequest());
		reset(second, NEW_PASSWORD).andExpect(status().isNoContent());
	}

	@Test
	void refusesExpiredAndInventedLinks() throws Exception {
		forgot("ana@example.com");
		String token = tokenOf(this.mailBox.next());
		this.jdbc.update("UPDATE password_reset_token SET expires_at = expires_at - INTERVAL '31 minutes'");

		reset(token, NEW_PASSWORD).andExpect(status().isBadRequest());
		reset("invented", NEW_PASSWORD).andExpect(status().isBadRequest());
		reset("", NEW_PASSWORD).andExpect(status().isBadRequest());
		reset("a".repeat(101), NEW_PASSWORD).andExpect(status().isBadRequest());
		assertThat(this.auth.login("ana@example.com", PASSWORD, IP).accessToken()).isNotBlank();
	}

	@Test
	void aRefusedPasswordDoesNotSpendTheLink() throws Exception {
		forgot("ana@example.com");
		String token = tokenOf(this.mailBox.next());

		reset(token, "short").andExpect(status().isBadRequest());
		reset(token, "ana@example.com").andExpect(status().isBadRequest());
		reset(token, "é".repeat(40)).andExpect(status().isBadRequest());
		reset(token, NEW_PASSWORD).andExpect(status().isNoContent());
	}

	@Test
	void theSameLinkAtTheSameTimeWorksOnlyOnce() throws Exception {
		forgot("ana@example.com");
		String token = tokenOf(this.mailBox.next());
		Callable<Integer> use = () -> reset(token, NEW_PASSWORD).andReturn().getResponse().getStatus();

		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			List<Integer> answers = executor.invokeAll(List.of(use, use)).stream().map((result) -> {
				try {
					return result.get();
				}
				catch (Exception ex) {
					throw new IllegalStateException(ex);
				}
			}).toList();
			assertThat(answers).containsExactlyInAnyOrder(204, 400);
		}
	}

	@Test
	void limitsTheRequestsForTheSameEmailRegisteredOrNot() throws Exception {
		for (String email : new String[] { "ana@example.com", "nobody@example.com" }) {
			this.limits.clear();
			for (int i = 0; i < 3; i++) {
				forgot(email).andExpect(status().isAccepted());
			}
			forgot(email).andExpect(status().isTooManyRequests()).andExpect(header().exists(HttpHeaders.RETRY_AFTER));
		}
	}

	@Test
	void aMailServerDownDoesNotShowInTheAnswer() throws Exception {
		this.mailBox.failing = true;
		forgot("ana@example.com").andExpect(status().isAccepted());
		this.mailBox.attempted();
		this.mailBox.failing = false;

		forgot("ana@example.com").andExpect(status().isAccepted());
		assertThat(this.mailBox.next().getText()).contains(LINK);
	}

	@Test
	void theOptionsSayItIsOn() throws Exception {
		this.mockMvc.perform(get("/auth/options"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.passwordReset").value(true));
	}

	private void assertRefused(Runnable action) {
		assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(action::run)
			.satisfies((ex) -> assertThat(ex.getStatusCode().value()).isEqualTo(401));
	}

	private static String tokenOf(SimpleMailMessage message) {
		String text = message.getText();
		assertThat(text).contains(LINK);
		return text.substring(text.indexOf(LINK) + LINK.length()).lines().findFirst().orElseThrow().trim();
	}

	private ResultActions forgot(String email) throws Exception {
		return this.mockMvc.perform(post("/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"" + email + "\"}"));
	}

	private ResultActions reset(String token, String password) throws Exception {
		return this.mockMvc.perform(post("/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}"));
	}

	@TestConfiguration
	static class MailConfiguration {

		@Bean
		MailBox mailBox() {
			return new MailBox();
		}

	}

	static class MailBox extends JavaMailSenderImpl {

		private final BlockingQueue<SimpleMailMessage> messages = new LinkedBlockingQueue<>();

		private final BlockingQueue<Boolean> attempts = new LinkedBlockingQueue<>();

		private volatile boolean failing;

		@Override
		public void send(SimpleMailMessage... simpleMessages) {
			this.attempts.add(true);
			if (this.failing) {
				throw new MailSendException("down");
			}
			this.messages.addAll(List.of(simpleMessages));
		}

		SimpleMailMessage next() throws InterruptedException {
			SimpleMailMessage message = this.messages.poll(10, TimeUnit.SECONDS);
			assertThat(message).as("e-mail sent").isNotNull();
			return message;
		}

		void attempted() throws InterruptedException {
			assertThat(this.attempts.poll(10, TimeUnit.SECONDS)).as("e-mail attempted").isTrue();
		}

		boolean isEmpty() {
			return this.messages.isEmpty();
		}

		void reset() {
			this.messages.clear();
			this.attempts.clear();
			this.failing = false;
		}

	}

}
