package br.com.searchjob.auth.config;

import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.Supplier;

/** Lets the request through only with the service token in the X-Sync-Token header. */
public class SyncTokenAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

	public static final String HEADER = "X-Sync-Token";

	static final int MIN_LENGTH = 32;

	private final byte[] expectedDigest;

	public SyncTokenAuthorizationManager(String syncToken) {
		if (syncToken == null || syncToken.isBlank()) {
			this.expectedDigest = null;
			return;
		}
		if (syncToken.length() < MIN_LENGTH) {
			throw new IllegalStateException("SYNC_TOKEN must have at least " + MIN_LENGTH + " characters");
		}
		this.expectedDigest = sha256(syncToken);
	}

	@Override
	public AuthorizationResult authorize(Supplier<? extends Authentication> authentication,
			RequestAuthorizationContext context) {
		if (this.expectedDigest == null) {
			return new AuthorizationDecision(false);
		}
		String given = context.getRequest().getHeader(HEADER);
		if (given == null) {
			return new AuthorizationDecision(false);
		}
		// both sides are hashed first, so the comparison has the same length every time
		return new AuthorizationDecision(MessageDigest.isEqual(this.expectedDigest, sha256(given)));
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}

}
