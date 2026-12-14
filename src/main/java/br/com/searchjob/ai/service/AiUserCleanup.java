package br.com.searchjob.ai.service;

import br.com.searchjob.ai.repository.ApplicationAnswerRepository;
import br.com.searchjob.user.UserDeletedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Deletes the answer drafts of a user that was deleted. The user domain does not know
 * this package: it only publishes {@link UserDeletedEvent}, and this listener runs in the
 * same transaction (the database does not check foreign keys, so nothing else would stop
 * an orphan).
 */
@Component
@RequiredArgsConstructor
public class AiUserCleanup {

	private final ApplicationAnswerRepository answers;

	@EventListener
	public void onUserDeleted(UserDeletedEvent event) {
		this.answers.deleteByUserId(event.userId());
	}

}
