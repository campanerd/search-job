package br.com.searchjob.profile.repository;

import br.com.searchjob.profile.dto.ProfileTechnologyResponse;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class ProfileTechnologyQuery {

	private final ProfileTechnologyRepository repository;

	private final TechnologyRepository technologyRepository;

	private final ProfileQuery profileQuery;

	/**
	 * Tecnologias do perfil ordenadas pelo nome da tecnologia (sem diferenciar
	 * maiúsculas).
	 */
	/** Same list, for a profile of this user; another user's profile is "not found". */
	@Transactional(readOnly = true)
	public List<ProfileTechnologyResponse> listProfileTechnologies(Long userId, Long profileId) {
		this.profileQuery.getProfile(userId, profileId);
		return listProfileTechnologies(profileId);
	}

	@Transactional(readOnly = true)
	public List<ProfileTechnologyResponse> listProfileTechnologies(Long profileId) {
		this.profileQuery.getProfile(profileId);
		List<ProfileTechnology> links = this.repository.findByProfileId(profileId);
		Map<Long, Technology> technologies = this.technologyRepository
			.findAllById(links.stream().map(ProfileTechnology::getTechnologyId).toList())
			.stream()
			.collect(Collectors.toMap(Technology::getId, Function.identity()));
		return links.stream()
			.map((link) -> ProfileTechnologyResponse.from(link, technologies.get(link.getTechnologyId())))
			.sorted(Comparator.comparing(ProfileTechnologyResponse::name, String.CASE_INSENSITIVE_ORDER))
			.toList();
	}

}
