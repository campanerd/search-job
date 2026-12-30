package br.com.searchjob.auth.service;

import br.com.searchjob.auth.config.AuthProperties;
import br.com.searchjob.user.enums.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * Issues the access token: a short JWT with the user id and the role, and no personal
 * data. A role changed in the database only reaches the token at the next login or
 * refresh.
 */
@Component
@RequiredArgsConstructor
public class AccessTokenService {

	public static final String ROLE_CLAIM = "role";

	private final JwtEncoder encoder;

	private final AuthProperties properties;

	private final Clock clock;

	public String issue(Long userId, Role role) {
		Instant now = this.clock.instant();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(this.properties.jwt().issuer())
			.subject(Long.toString(userId))
			.claim(ROLE_CLAIM, role.name())
			.issuedAt(now)
			.expiresAt(now.plus(this.properties.jwt().accessTokenTtl()))
			.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
		return this.encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	public long expiresInSeconds() {
		return this.properties.jwt().accessTokenTtl().toSeconds();
	}

}
