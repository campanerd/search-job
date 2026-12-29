package br.com.searchjob.auth.service;

import br.com.searchjob.auth.config.AuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;

/**
 * Checks the ID token of "Sign in with Google": signed by Google, for our client id and
 * not expired. It is off until there is a client id (GOOGLE_CLIENT_ID).
 */
@Component
public class GoogleTokenVerifier {

	private static final Logger log = LoggerFactory.getLogger(GoogleTokenVerifier.class);

	private static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	private final String clientId;

	private final JwtDecoder decoder;

	public GoogleTokenVerifier(AuthProperties properties) {
		this.clientId = properties.google().clientId().trim();
		// not a bean: the only JwtDecoder of the app is the one of our own tokens
		this.decoder = enabled() ? decoder(properties.google().jwkSetUri()) : null;
	}

	public boolean enabled() {
		return !this.clientId.isEmpty();
	}

	/** The public id the Google button needs; null when it is off. */
	public String clientId() {
		return enabled() ? this.clientId : null;
	}

	GoogleAccount verify(String credential) {
		Jwt jwt;
		try {
			jwt = this.decoder.decode(credential);
		}
		catch (BadJwtException ex) {
			throw invalid();
		}
		catch (JwtException ex) {
			log.error("Could not check a Google login: {}", ex.getMessage());
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not reach Google, try again");
		}
		String subject = jwt.getSubject();
		String email = jwt.getClaimAsString("email");
		if (subject == null || subject.isBlank() || subject.length() > 255 || email == null || email.isBlank()
				|| email.length() > 254 || !"true".equals(jwt.getClaimAsString("email_verified"))) {
			throw invalid();
		}
		String normalized = AuthService.normalizeEmail(email);
		return new GoogleAccount(subject, normalized, jwt.getClaimAsString("name"),
				normalized.endsWith("@gmail.com") || jwt.hasClaim("hd"));
	}

	private NimbusJwtDecoder decoder(String jwkSetUri) {
		SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
		requests.setConnectTimeout(TIMEOUT);
		requests.setReadTimeout(TIMEOUT);
		NimbusJwtDecoder nimbus = NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
			.restOperations(new RestTemplate(requests))
			.build();
		nimbus.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(),
				new JwtClaimValidator<Instant>(JwtClaimNames.EXP, Objects::nonNull),
				new JwtClaimValidator<Object>(JwtClaimNames.ISS,
						(issuer) -> issuer != null && ISSUERS.contains(issuer.toString())),
				new JwtClaimValidator<Collection<String>>(JwtClaimNames.AUD,
						(audience) -> audience != null && audience.contains(this.clientId))));
		return nimbus;
	}

	private static ResponseStatusException invalid() {
		return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Google login");
	}

	/**
	 * Who logged in. {@code ownsEmail}: Google runs the mailbox (Gmail or a Workspace
	 * domain), so it knows who the owner is now. For other addresses it only knows that
	 * the person had the mailbox when the Google account was created.
	 */
	record GoogleAccount(String subject, String email, String name, boolean ownsEmail) {
	}

}
