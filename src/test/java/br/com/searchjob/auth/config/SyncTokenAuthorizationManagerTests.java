package br.com.searchjob.auth.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyncTokenAuthorizationManagerTests {

	private static final String TOKEN = "a-service-token-with-32-characters!!";

	@Test
	void letsThroughOnlyTheConfiguredToken() {
		SyncTokenAuthorizationManager manager = new SyncTokenAuthorizationManager(TOKEN);

		assertThat(granted(manager, TOKEN)).isTrue();
		assertThat(granted(manager, TOKEN + "x")).isFalse();
		assertThat(granted(manager, "")).isFalse();
		assertThat(granted(manager, null)).isFalse();
	}

	@Test
	void nobodyGetsThroughWithoutAConfiguredToken() {
		SyncTokenAuthorizationManager manager = new SyncTokenAuthorizationManager("");

		assertThat(granted(manager, "")).isFalse();
		assertThat(granted(manager, "anything")).isFalse();
	}

	@Test
	void refusesAShortTokenAtStartup() {
		assertThatThrownBy(() -> new SyncTokenAuthorizationManager("short-token"))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("32");
	}

	private static boolean granted(SyncTokenAuthorizationManager manager, String header) {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/sync");
		if (header != null) {
			request.addHeader(SyncTokenAuthorizationManager.HEADER, header);
		}
		return manager.authorize(() -> null, new RequestAuthorizationContext(request)).isGranted();
	}

}
