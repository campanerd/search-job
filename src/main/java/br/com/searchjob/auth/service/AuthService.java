package br.com.searchjob.auth.service;

import br.com.searchjob.auth.config.AuthProperties;
import br.com.searchjob.auth.model.RefreshToken;
import br.com.searchjob.auth.repository.RefreshTokenRepository;
import br.com.searchjob.user.enums.Role;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserCommand;
import br.com.searchjob.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/** Sign up, log in, refresh and log out. */
@Service
public class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private static final int MAX_PASSWORD_BYTES = 72;

	private static final int MAX_REFRESH_TOKEN_LENGTH = 100;

	private static final String INVALID_CREDENTIALS = "Invalid e-mail or password";

	private static final String INVALID_SESSION = "Invalid or expired session";

	private final UserRepository users;

	private final UserCommand userCommand;

	private final RefreshTokenRepository refreshTokens;

	private final PasswordEncoder passwordEncoder;

	private final AccessTokenService accessTokens;

	private final AuthRateLimits limits;

	private final AuthProperties properties;

	private final Clock clock;

	private final SecureRandom random = new SecureRandom();

	// checked when the e-mail is unknown, so the answer takes as long as a wrong password
	private final String dummyHash;

	public AuthService(UserRepository users, UserCommand userCommand, RefreshTokenRepository refreshTokens,
			PasswordEncoder passwordEncoder, AccessTokenService accessTokens, AuthRateLimits limits,
			AuthProperties properties, Clock clock) {
		this.users = users;
		this.userCommand = userCommand;
		this.refreshTokens = refreshTokens;
		this.passwordEncoder = passwordEncoder;
		this.accessTokens = accessTokens;
		this.limits = limits;
		this.properties = properties;
		this.clock = clock;
		this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
	}

	@Transactional
	public User register(String name, String email, String password, String ip) {
		this.limits.registerByIp().consume(ip);
		String trimmedName = name.trim();
		String normalizedEmail = normalizeEmail(email);
		if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password longer than 72 bytes");
		}
		if (password.equalsIgnoreCase(normalizedEmail) || password.equalsIgnoreCase(trimmedName)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must not be the e-mail or the name");
		}
		return this.userCommand.registerUser(trimmedName, normalizedEmail, this.passwordEncoder.encode(password));
	}

	@Transactional
	public Session login(String email, String password, String ip) {
		this.limits.loginByIp().consume(ip);
		String normalizedEmail = normalizeEmail(email);
		this.limits.loginByAccount().consume(normalizedEmail);

		User user = this.users.findByEmailIgnoreCase(normalizedEmail).orElse(null);
		boolean tooLong = password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES;
		String hash = (user != null && user.getPasswordHash() != null) ? user.getPasswordHash() : this.dummyHash;
		boolean matches = this.passwordEncoder.matches(tooLong ? "" : password, hash);
		if (user == null || user.getPasswordHash() == null || tooLong || !matches) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
		}
		this.limits.loginByAccount().reset(normalizedEmail);
		LocalDateTime now = LocalDateTime.now(this.clock);
		this.refreshTokens.deleteExpired(user.getId(), now);
		return newSession(user.getId(), user.getRole(), UUID.randomUUID().toString(), now);
	}

	/** A reused token ends its whole session: the owner or a thief used it before. */
	@Transactional(noRollbackFor = ResponseStatusException.class)
	public Session refresh(String rawToken, String ip) {
		this.limits.refreshByIp().consume(ip);
		if (rawToken == null || rawToken.isBlank() || rawToken.length() > MAX_REFRESH_TOKEN_LENGTH) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_SESSION);
		}
		LocalDateTime now = LocalDateTime.now(this.clock);
		RefreshToken token = this.refreshTokens.findByTokenHash(sha256(rawToken))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_SESSION));
		if (token.isRevoked()) {
			int revoked = this.refreshTokens.revokeFamily(token.getFamilyId(), now);
			log.warn("Reused refresh token of user {}: revoked {} active token(s) of its family", token.getUserId(),
					revoked);
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_SESSION);
		}
		if (token.isExpired(now)) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_SESSION);
		}
		// the new access token carries the role the user has now
		User user = this.users.findById(token.getUserId())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_SESSION));
		token.revoke(now);
		return newSession(user.getId(), user.getRole(), token.getFamilyId(), now);
	}

	/** Revokes the session; an unknown or missing token is not an error. */
	@Transactional
	public void logout(String rawToken) {
		if (rawToken == null || rawToken.isBlank() || rawToken.length() > MAX_REFRESH_TOKEN_LENGTH) {
			return;
		}
		LocalDateTime now = LocalDateTime.now(this.clock);
		this.refreshTokens.findByTokenHash(sha256(rawToken))
			.ifPresent((token) -> this.refreshTokens.revokeFamily(token.getFamilyId(), now));
	}

	private Session newSession(Long userId, Role role, String familyId, LocalDateTime now) {
		byte[] bytes = new byte[32];
		this.random.nextBytes(bytes);
		String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		LocalDateTime expiresAt = now.plus(this.properties.refreshToken().ttl());
		this.refreshTokens.save(new RefreshToken(userId, sha256(rawToken), familyId, expiresAt));
		return new Session(this.accessTokens.issue(userId, role), this.accessTokens.expiresInSeconds(), rawToken);
	}

	private static String normalizeEmail(String email) {
		return email.trim().toLowerCase(Locale.ROOT);
	}

	static String sha256(String value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}

	public record Session(String accessToken, long expiresIn, String refreshToken) {

		@Override
		public String toString() {
			return "Session[expiresIn=" + this.expiresIn + "]";
		}

	}

}
