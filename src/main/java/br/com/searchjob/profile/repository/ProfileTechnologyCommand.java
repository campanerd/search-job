package br.com.searchjob.profile.repository;

import br.com.searchjob.profile.dto.ProfileTechnologyRequest;
import br.com.searchjob.profile.dto.ProfileTechnologyResponse;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class ProfileTechnologyCommand {

	private final ProfileTechnologyRepository repository;

	private final TechnologyRepository technologyRepository;

	private final ProfileQuery profileQuery;

	private final ProfileTechnologyQuery query;

	/**
	 * Troca a lista inteira de tecnologias do perfil. Só apaga o que saiu da lista e só
	 * grava o que entrou ou mudou, para não apagar e reinserir o mesmo par na mesma
	 * transação.
	 */
	@Transactional
	public List<ProfileTechnologyResponse> replaceProfileTechnologies(Long userId, Long profileId,
			List<ProfileTechnologyRequest> items) {
		this.profileQuery.getProfile(userId, profileId);
		rejectRepeatedNames(items);

		Map<Long, ProfileTechnology> desired = new LinkedHashMap<>();
		for (ProfileTechnologyRequest item : items) {
			Technology technology = findOrCreateTechnology(item.name().trim());
			int weight = (item.weight() != null) ? item.weight() : 1;
			desired.put(technology.getId(),
					new ProfileTechnology(profileId, technology.getId(), item.requirement(), weight));
		}

		List<ProfileTechnology> removed = this.repository.findByProfileId(profileId)
			.stream()
			.filter((existing) -> !desired.containsKey(existing.getTechnologyId()))
			.toList();
		this.repository.deleteAll(removed);
		this.repository.saveAll(desired.values());
		this.repository.flush();
		return this.query.listProfileTechnologies(profileId);
	}

	private Technology findOrCreateTechnology(String name) {
		return this.technologyRepository.findByNameIgnoreCase(name)
			.orElseGet(() -> this.technologyRepository.save(new Technology(name)));
	}

	private static void rejectRepeatedNames(List<ProfileTechnologyRequest> items) {
		Set<String> seen = new HashSet<>();
		for (ProfileTechnologyRequest item : items) {
			if (!seen.add(item.name().trim().toLowerCase(Locale.ROOT))) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"Technology " + item.name().trim() + " appears more than once");
			}
		}
	}

}
