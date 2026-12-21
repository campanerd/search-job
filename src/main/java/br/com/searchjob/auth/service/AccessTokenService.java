package br.com.searchjob.auth.service;

import br.com.searchjob.auth.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/** Issues the access token: a short JWT with the user id and no personal data. */
@Component
@RequiredArgsConstructor
public class AccessTokenService {

	private final JwtEncoder encoder;

	private final AuthProperties properties;

	private final Clock clock;

	public String issue(Long userId) {
		Instant now = this.clock.instant();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(this.properties.jwt().issuer())
			.subject(Long.toString(userId))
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
