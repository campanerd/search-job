package br.com.searchjob.auth.service;

import br.com.searchjob.auth.config.AuthProperties;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** Attempt limits of the login endpoints, per IP and per account. */
@Component
public class AuthRateLimits {

	private final AttemptLimiter loginByIp;

	private final AttemptLimiter loginByAccount;

	private final AttemptLimiter registerByIp;

	private final AttemptLimiter refreshByIp;

	public AuthRateLimits(AuthProperties properties, Clock clock) {
		AuthProperties.RateLimit limits = properties.rateLimit();
		this.loginByIp = new AttemptLimiter(limits.loginPerIp(), limits.window(), clock);
		this.loginByAccount = new AttemptLimiter(limits.loginPerAccount(), limits.window(), clock);
		this.registerByIp = new AttemptLimiter(limits.registerPerIp(), limits.window(), clock);
		this.refreshByIp = new AttemptLimiter(limits.refreshPerIp(), limits.window(), clock);
	}

	public AttemptLimiter loginByIp() {
		return this.loginByIp;
	}

	public AttemptLimiter loginByAccount() {
		return this.loginByAccount;
	}

	public AttemptLimiter registerByIp() {
		return this.registerByIp;
	}

	public AttemptLimiter refreshByIp() {
		return this.refreshByIp;
	}

	public void clear() {
		this.loginByIp.clear();
		this.loginByAccount.clear();
		this.registerByIp.clear();
		this.refreshByIp.clear();
	}

}
