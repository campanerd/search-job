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

	// leaves room for the number of a repeated name
	private static final int MAX_BASE_NAME = 90;

	private final UserRepository repository;

	private final UserQuery query;

	private final ProfileRepository profileRepository;

	private final JobApplicationRepository jobApplicationRepository;

	private final UserSkillRepository userSkillRepository;

	private final ApplicationEventPublisher events;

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

	/**
	 * Creates a user that logs in with Google. The name is unique in the app, so a name
	 * already in use gets a number ("Ana 2").
	 */
	@Transactional
	public User registerGoogleUser(String name, String email, String googleSubject, boolean emailVerified) {
		User user = new User(freeName(name, email), email, null);
		user.linkGoogle(googleSubject);
		if (emailVerified) {
			user.verifyEmail();
		}
		try {
			return this.repository.saveAndFlush(user);
		}
		catch (DataIntegrityViolationException ex) {
			// the same first login twice at the same time
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Account being created, try again");
		}
	}

	private String freeName(String name, String email) {
		String base = (name != null) ? name.replaceAll("[\\p{Cc}\\s]+", " ").trim() : "";
		if (base.isEmpty()) {
			base = email.substring(0, email.indexOf('@') > 0 ? email.indexOf('@') : email.length());
		}
		base = base.substring(0, Math.min(base.length(), MAX_BASE_NAME)).trim();
		String candidate = base;
		for (int i = 2; this.repository.existsByNameIgnoreCase(candidate); i++) {
			candidate = base + " " + i;
		}
		return candidate;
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
