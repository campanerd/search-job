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
		@DefaultValue("") String syncToken, @DefaultValue RateLimit rateLimit) {

	public record Jwt(@DefaultValue("") String secret, @DefaultValue("search-job") String issuer,
			@DefaultValue("15m") Duration accessTokenTtl, @DefaultValue("false") boolean requireSecret) {
	}

	public record RefreshToken(@DefaultValue("30d") Duration ttl, @DefaultValue("/auth") String cookiePath,
			@DefaultValue("false") boolean cookieSecure) {
	}

	public record RateLimit(@DefaultValue("15m") Duration window, @DefaultValue("20") int loginPerIp,
			@DefaultValue("5") int loginPerAccount, @DefaultValue("5") int registerPerIp,
			@DefaultValue("60") int refreshPerIp) {
	}

}
