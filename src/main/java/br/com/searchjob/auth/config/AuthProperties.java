package br.com.searchjob.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Login settings. The secrets come only from environment variables (JWT_SECRET and
 * SYNC_TOKEN).
 */
@ConfigurationProperties("auth")
public record AuthProperties(@DefaultValue Jwt jwt, @DefaultValue RefreshToken refreshToken,
		@DefaultValue("") String syncToken, @DefaultValue RateLimit rateLimit,
		@DefaultValue PasswordReset passwordReset, @DefaultValue Google google) {

	public record Jwt(@DefaultValue("") String secret, @DefaultValue("search-job") String issuer,
			@DefaultValue("15m") Duration accessTokenTtl, @DefaultValue("false") boolean requireSecret) {
	}

	public record RefreshToken(@DefaultValue("30d") Duration ttl, @DefaultValue("/auth") String cookiePath,
			@DefaultValue("false") boolean cookieSecure) {
	}

	public record RateLimit(@DefaultValue("15m") Duration window, @DefaultValue("20") int loginPerIp,
			@DefaultValue("5") int loginPerAccount, @DefaultValue("5") int registerPerIp,
			@DefaultValue("60") int refreshPerIp, @DefaultValue("10") int forgotPasswordPerIp,
			@DefaultValue("3") int forgotPasswordPerAccount, @DefaultValue("20") int resetPasswordPerIp) {
	}

	/**
	 * The link of "forgot my password": how long it works, who sends it and the address
	 * of the front it opens.
	 */
	public record PasswordReset(@DefaultValue("30m") Duration ttl, @DefaultValue("") String from,
			@DefaultValue("") String publicUrl) {
	}

	/** Sign in with Google; the client id is public, not a secret. */
	public record Google(@DefaultValue("") String clientId,
			@DefaultValue("https://www.googleapis.com/oauth2/v3/certs") String jwkSetUri) {
	}

}
