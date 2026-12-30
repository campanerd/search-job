package br.com.searchjob.profile.repository;

import br.com.searchjob.profile.dto.ProfileRequest;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.user.repository.UserQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class ProfileCommand {

	private final ProfileRepository repository;

	private final ProfileQuery query;

	private final UserQuery userQuery;

	private final ProfileTechnologyRepository technologyRepository;

	@Transactional
	public Profile createProfile(Long userId, ProfileRequest request) {
		this.userQuery.getUser(userId);
		String name = request.name().trim();
		if (this.repository.existsByUserIdAndNameIgnoreCase(userId, name)) {
			throw nameAlreadyExists(name);
		}
		Profile profile = new Profile(userId, name, request.level(), request.area(), request.workMode(),
				request.contractType(), trimToNull(request.city()), trimToNull(request.state()), request.minSalary());
		profile.changeIntent(trimToNull(request.intent()));
		return this.repository.save(profile);
	}

	@Transactional
	public Profile updateProfile(Long userId, Long id, ProfileRequest request) {
		Profile profile = this.query.getProfile(userId, id);
		String name = request.name().trim();
		if (this.repository.existsByUserIdAndNameIgnoreCaseAndIdNot(userId, name, id)) {
			throw nameAlreadyExists(name);
		}
		profile.update(name, request.level(), request.area(), request.workMode(), request.contractType(),
				trimToNull(request.city()), trimToNull(request.state()), request.minSalary());
		// intent ausente (null) mantém o texto atual; texto vazio apaga
		if (request.intent() != null) {
			profile.changeIntent(trimToNull(request.intent()));
		}
		return profile;
	}

	@Transactional
	public void deleteProfile(Long userId, Long id) {
		Profile profile = this.query.getProfile(userId, id);
		this.technologyRepository.deleteByProfileId(id);
		this.repository.delete(profile);
	}

	private static ResponseStatusException nameAlreadyExists(String name) {
		return new ResponseStatusException(HttpStatus.CONFLICT, "This user already has a profile named " + name);
	}

	private static String trimToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

}
