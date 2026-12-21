package br.com.searchjob.user.repository;

import br.com.searchjob.jobapplication.repository.JobApplicationRepository;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.user.UserDeletedEvent;
import br.com.searchjob.user.model.User;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class UserCommand {

	private final UserRepository repository;

	private final UserQuery query;

	private final ProfileRepository profileRepository;

	private final JobApplicationRepository jobApplicationRepository;

	private final UserSkillRepository userSkillRepository;

	private final ApplicationEventPublisher events;

	@Transactional
	public User createUser(String name, String about) {
		String trimmed = name.trim();
		if (this.repository.existsByNameIgnoreCase(trimmed)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "User " + trimmed + " already exists");
		}
		User user = new User(trimmed);
		user.changeAbout(trimToNull(about));
		return this.repository.save(user);
	}

	/**
	 * Creates a user that can log in. The caller has already turned the password into a
	 * hash.
	 */
	@Transactional
	public User registerUser(String name, String email, String passwordHash) {
		String trimmed = name.trim();
		if (this.repository.existsByEmailIgnoreCase(email)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail already registered");
		}
		if (this.repository.existsByNameIgnoreCase(trimmed)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "User " + trimmed + " already exists");
		}
		try {
			return this.repository.save(new User(trimmed, email, passwordHash));
		}
		catch (DataIntegrityViolationException ex) {
			// two sign-ups at the same time passed the checks above; the unique index
			// caught the second
			throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail or name already in use");
		}
	}

	@Transactional
	public User updateUser(Long id, String name, String about) {
		User user = this.query.getUser(id);
		String trimmed = name.trim();
		if (this.repository.existsByNameIgnoreCaseAndIdNot(trimmed, id)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "User " + trimmed + " already exists");
		}
		user.rename(trimmed);
		// about ausente (null) mantém o texto atual; texto vazio apaga
		if (about != null) {
			user.changeAbout(trimToNull(about));
		}
		return user;
	}

	@Transactional
	public void deleteUser(Long id) {
		User user = this.query.getUser(id);
		if (this.profileRepository.existsByUserId(id)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "User " + id + " still has profiles");
		}
		if (this.jobApplicationRepository.existsByUserId(id)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "User " + id + " still has applications");
		}
		this.userSkillRepository.deleteByUserId(id);
		// other domains that keep data of the user (the AI answers) clean it in this same
		// transaction
		this.events.publishEvent(new UserDeletedEvent(id));
		this.repository.delete(user);
	}

	private static String trimToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

}
