package br.com.searchjob.auth.service;

import br.com.searchjob.auth.repository.RefreshTokenRepository;
import br.com.searchjob.auth.service.GoogleTokenVerifier.GoogleAccount;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserCommand;
import br.com.searchjob.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;

/** Logs in with Google, creating the account or linking it to the one of the e-mail. */
@Service
@RequiredArgsConstructor
public class GoogleLoginService {

	private static final Logger log = LoggerFactory.getLogger(GoogleLoginService.class);

	private final GoogleTokenVerifier verifier;

	private final UserRepository users;

	private final UserCommand userCommand;

	private final RefreshTokenRepository refreshTokens;

	private final AuthService auth;

	private final AuthRateLimits limits;

	private final Clock clock;

	@Transactional
	public GoogleSession login(String credential, String ip) {
		if (!this.verifier.enabled()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Google login is off");
		}
		this.limits.loginByIp().consume(ip);
		GoogleAccount account = this.verifier.verify(credential);
		User user = this.users.findByGoogleSubject(account.subject()).orElse(null);
		if (user != null) {
			return new GoogleSession(this.auth.startSession(user), false);
		}
		user = this.users.findByEmailIgnoreCase(account.email()).orElse(null);
		if (user != null) {
			boolean passwordRemoved = link(user, account);
			return new GoogleSession(this.auth.startSession(user), passwordRemoved);
		}
		this.limits.registerByIp().consume(ip);
		user = this.userCommand.registerGoogleUser(account.name(), account.email(), account.subject(),
				account.ownsEmail());
		return new GoogleSession(this.auth.startSession(user), false);
	}

	/**
	 * Links the account that already has this e-mail. The sign-up does not check the
	 * e-mail, so whoever created that account may be someone else waiting for the owner
	 * to arrive: a password chosen before the e-mail was proved stops working, and so do
	 * its sessions.
	 * @return true when a password was removed
	 */
	private boolean link(User user, GoogleAccount account) {
		if (!account.ownsEmail() || user.getGoogleSubject() != null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"This e-mail already has an account: log in with the password");
		}
		boolean removePassword = !user.isEmailVerified() && user.getPasswordHash() != null;
		if (removePassword) {
			user.changePasswordHash(null);
		}
		user.linkGoogle(account.subject());
		user.verifyEmail();
		this.users.saveAndFlush(user);
		if (removePassword) {
			this.refreshTokens.revokeAll(user.getId(), LocalDateTime.now(this.clock));
		}
		log.info("User {} linked to a Google account (password removed: {})", user.getId(), removePassword);
		return removePassword;
	}

	public record GoogleSession(AuthService.Session session, boolean passwordRemoved) {
	}

}
