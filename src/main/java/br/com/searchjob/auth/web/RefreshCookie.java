package br.com.searchjob.auth.web;

import br.com.searchjob.auth.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * The cookie with the refresh token. HttpOnly: scripts cannot read it. SameSite=Strict:
 * no CSRF on refresh and logout.
 */
@Component
@RequiredArgsConstructor
class RefreshCookie {

	private final AuthProperties properties;

	String with(String refreshToken) {
		return build(refreshToken, this.properties.refreshToken().ttl());
	}

	String erased() {
		return build("", Duration.ZERO);
	}

	private String build(String value, Duration maxAge) {
		return ResponseCookie.from(AuthController.REFRESH_COOKIE, value)
			.httpOnly(true)
			.secure(this.properties.refreshToken().cookieSecure())
			.sameSite("Strict")
			.path(this.properties.refreshToken().cookiePath())
			.maxAge(maxAge)
			.build()
			.toString();
	}

}
