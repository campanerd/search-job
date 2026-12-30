package br.com.searchjob.auth.service;

import br.com.searchjob.auth.config.AuthProperties;
import br.com.searchjob.auth.model.PasswordResetToken;
import br.com.searchjob.auth.repository.PasswordResetTokenRepository;
import br.com.searchjob.auth.repository.RefreshTokenRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** "Forgot my password": sends a link by e-mail and changes the password with it. */
@Service
public class PasswordResetService {

	private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

	private static final int MAX_WAITING = 100;

	private static final String INVALID_LINK = "Invalid or expired link";

	private final UserRepository users;

	private final PasswordResetTokenRepository resetTokens;

	private final RefreshTokenRepository refreshTokens;

	private final PasswordEncoder passwordEncoder;

	private final PasswordResetMailer mailer;

	private final AuthRateLimits limits;

	private final AuthProperties properties;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final ExecutorService executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
			new ArrayBlockingQueue<>(MAX_WAITING), Thread.ofPlatform().daemon().name("password-reset-mail").factory());

	public PasswordResetService(UserRepository users, PasswordResetTokenRepository resetTokens,
			RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder, PasswordResetMailer mailer,
			AuthRateLimits limits, AuthProperties properties, TransactionTemplate transaction, Clock clock) {
		this.users = users;
		this.resetTokens = resetTokens;
		this.refreshTokens = refreshTokens;
		this.passwordEncoder = passwordEncoder;
		this.mailer = mailer;
		this.limits = limits;
		this.properties = properties;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * Everything that depends on the e-mail being registered happens after the answer, in
	 * another thread: neither the answer nor its time tells who has an account.
	 */
	public void request(String email, String ip) {
		if (!this.mailer.enabled()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Password reset by e-mail is off");
		}
		String normalized = AuthService.normalizeEmail(email);
		this.limits.forgotPasswordByIp().consume(ip);
		this.limits.forgotPasswordByAccount().consume(normalized);
		try {
			this.executor.execute(() -> sendLink(normalized));
		}
		catch (RejectedExecutionException ex) {
			log.warn("Too many password reset e-mails waiting: one was dropped");
		}
	}

	private void sendLink(String email) {
		try {
			User user = this.users.findByEmailIgnoreCase(email).orElse(null);
			if (user == null) {
				return;
			}
			String token = SecretTokens.random();
			LocalDateTime expiresAt = LocalDateTime.now(this.clock).plus(this.properties.passwordReset().ttl());
			// a new link replaces the previous one
			this.transaction.executeWithoutResult((status) -> {
				this.resetTokens.deleteAllOf(user.getId());
				this.resetTokens.save(new PasswordResetToken(user.getId(), SecretTokens.sha256(token), expiresAt));
			});
			this.mailer.send(user.getEmail(), token);
			log.info("Password reset link sent to user {}", user.getId());
		}
		catch (RuntimeException ex) {
			// only the type: the message of a mail error may bring the address
			log.error("Could not send a password reset link: {}", ex.getClass().getName());
		}
	}

	/** Changes the password, spends the link and logs the user out everywhere. */
	@Transactional
	public void reset(String token, String password, String ip) {
		this.limits.resetPasswordByIp().consume(ip);
		LocalDateTime now = LocalDateTime.now(this.clock);
		PasswordResetToken saved = SecretTokens.plausible(token)
				? this.resetTokens.findByTokenHash(SecretTokens.sha256(token)).orElse(null) : null;
		User user = (saved != null && !saved.isExpired(now)) ? this.users.findById(saved.getUserId()).orElse(null)
				: null;
		if (user == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_LINK);
		}
		PasswordPolicy.check(password, user.getEmail(), user.getName());
		user.changePasswordHash(this.passwordEncoder.encode(password));
		// the link only arrives in the mailbox
		user.verifyEmail();
		this.users.saveAndFlush(user);
		this.resetTokens.deleteAllOf(user.getId());
		this.refreshTokens.revokeAll(user.getId(), now);
		// whoever proved to own the e-mail does not wait for the wrong attempts of others
		this.limits.loginByAccount().reset(AuthService.normalizeEmail(user.getEmail()));
		log.info("User {} changed the password by the e-mail link", user.getId());
	}

	@PreDestroy
	void stop() {
		this.executor.shutdownNow();
	}

}
