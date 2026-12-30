package br.com.searchjob.support;

import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Every request of the injected {@code MockMvc} goes as a logged-in user, so the tests of
 * each feature test the feature and not the login. The login itself is tested in the
 * {@code auth} package, with a {@code MockMvc} built without this default.
 * <p>
 * The user is {@link #USER_ID} unless the test calls {@link #loginAs(long)}, for example
 * with the id of a user it just created; {@link EmptyDatabaseTestListener} puts it back
 * before each test.
 */
@Configuration(proxyBeanMethods = false)
public class LoggedInMockMvcConfiguration {

	public static final String USER_ID = "1";

	/** Service token for the test classes that start a sync (set as auth.sync-token). */
	public static final String SYNC_TOKEN = "test-sync-token-long-enough-for-the-rule-0123";

	private static volatile String subject = USER_ID;

	/** From now on the requests of this test go as this user. */
	public static void loginAs(long userId) {
		subject = Long.toString(userId);
	}

	/** Sends one request as this user, whatever {@link #loginAs(long)} set. */
	public static RequestPostProcessor as(long userId) {
		return jwt().jwt((token) -> token.subject(Long.toString(userId)));
	}

	static void resetUser() {
		subject = USER_ID;
	}

	@Bean
	MockMvcBuilderCustomizer loggedInByDefault() {
		// The subject is read when each request is sent, so loginAs works after the setup
		return (builder) -> builder.defaultRequest(
				get("/").with((request) -> jwt().jwt((token) -> token.subject(subject)).postProcessRequest(request)));
	}

}
