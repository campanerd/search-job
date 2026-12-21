package br.com.searchjob.support;

import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Every request of the injected {@code MockMvc} goes as a logged-in user, so the tests of
 * each feature test the feature and not the login. The login itself is tested in the
 * {@code auth} package, with a {@code MockMvc} built without this default.
 */
@Configuration(proxyBeanMethods = false)
public class LoggedInMockMvcConfiguration {

	public static final String USER_ID = "1";

	/** Service token for the test classes that start a sync (set as auth.sync-token). */
	public static final String SYNC_TOKEN = "test-sync-token-long-enough-for-the-rule-0123";

	@Bean
	MockMvcBuilderCustomizer loggedInByDefault() {
		return (builder) -> builder.defaultRequest(get("/").with(jwt().jwt((token) -> token.subject(USER_ID))));
	}

}
