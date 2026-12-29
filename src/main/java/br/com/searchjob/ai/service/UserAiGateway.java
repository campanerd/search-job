package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;
import br.com.searchjob.ai.repository.AiUsageRepository;
import br.com.searchjob.user.enums.Role;
import br.com.searchjob.user.repository.UserQuery;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/**
 * The door to the model for what a user asks. A USER has a daily limit; DEV and ADMIN do
 * not. The limit of the whole app ({@link AiGateway}) still counts for everybody.
 */
@Component
public class UserAiGateway {

	private final AiGateway gateway;

	private final UserQuery userQuery;

	private final AiUsageRepository usage;

	private final Clock clock;

	private final int limit;

	public UserAiGateway(AiGateway gateway, UserQuery userQuery, AiUsageRepository usage, Clock clock,
			@Value("${ai.max-requests-per-user-per-day:10}") int limit) {
		if (limit < 1) {
			throw new IllegalArgumentException("ai.max-requests-per-user-per-day must be at least 1");
		}
		this.gateway = gateway;
		this.userQuery = userQuery;
		this.usage = usage;
		this.clock = clock;
		this.limit = limit;
	}

	/**
	 * Asks the model for this user. The limit of the user comes first: whoever is above
	 * it cannot spend the requests of the others.
	 */
	public AiResponse ask(Long userId, AiRequest request) {
		this.gateway.requireEnabled();
		// the role comes from the database, so a change is worth right away
		if (this.userQuery.getUser(userId).getRole() == Role.USER
				&& !this.usage.tryAcquire(userId, LocalDate.now(this.clock), this.limit)) {
			throw AiException.userQuotaExceeded(this.limit);
		}
		return this.gateway.ask(request);
	}

}
