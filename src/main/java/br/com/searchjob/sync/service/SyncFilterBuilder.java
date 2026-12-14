package br.com.searchjob.sync.service;

import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.profile.repository.ProfileTechnologyRepository;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns profiles into the filters the sync sends to a source. The profile filters (level,
 * area, work mode, contract type) go as they are. The search term is the name of each
 * REQUIRED technology of the profile, one search per term (a profile without REQUIRED
 * technologies makes one search with no term). Equal filters are not removed here: the
 * sync does it with {@link br.com.searchjob.sync.SearchKeys}. City, state and minimum
 * salary are not sent; they stay on our side, when the jobs are searched in the database.
 */
@Component
@RequiredArgsConstructor
public class SyncFilterBuilder {

	/**
	 * SQLite limits the variables of a query (about 999): ids go in blocks of this size.
	 */
	static final int BLOCK_SIZE = 500;

	private final ProfileRepository profileRepository;

	private final ProfileTechnologyRepository profileTechnologyRepository;

	private final TechnologyRepository technologyRepository;

	/**
	 * @param profileIds the profiles to use; null or empty means every profile
	 * @throws ResponseStatusException 404 if some of the profiles does not exist
	 */
	public List<JobFilter> build(Collection<Long> profileIds) {
		List<Profile> profiles = loadProfiles(profileIds);
		List<JobFilter> filters = new ArrayList<>();
		for (Profile profile : profiles) {
			List<String> terms = requiredTerms(profile);
			if (terms.isEmpty()) {
				filters.add(filter(profile, null));
			}
			for (String term : terms) {
				filters.add(filter(profile, term));
			}
		}
		return filters;
	}

	private List<Profile> loadProfiles(Collection<Long> profileIds) {
		if (profileIds == null || profileIds.isEmpty()) {
			return this.profileRepository.findAll(Sort.by("id"));
		}
		List<Long> ids = new ArrayList<>(new LinkedHashSet<>(profileIds));
		Map<Long, Profile> found = new HashMap<>();
		for (int start = 0; start < ids.size(); start += BLOCK_SIZE) {
			List<Long> block = ids.subList(start, Math.min(start + BLOCK_SIZE, ids.size()));
			this.profileRepository.findAllById(block).forEach((profile) -> found.put(profile.getId(), profile));
		}
		List<Long> missing = ids.stream().filter((id) -> !found.containsKey(id)).toList();
		if (!missing.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile(s) not found: " + missing);
		}
		return ids.stream().map(found::get).toList();
	}

	private List<String> requiredTerms(Profile profile) {
		List<Long> technologyIds = this.profileTechnologyRepository.findByProfileId(profile.getId())
			.stream()
			.filter((link) -> link.getRequirement() == Requirement.REQUIRED)
			.map(ProfileTechnology::getTechnologyId)
			.sorted()
			.toList();
		Map<Long, Technology> technologies = new HashMap<>();
		for (int start = 0; start < technologyIds.size(); start += BLOCK_SIZE) {
			List<Long> block = technologyIds.subList(start, Math.min(start + BLOCK_SIZE, technologyIds.size()));
			this.technologyRepository.findAllById(block)
				.forEach((technology) -> technologies.put(technology.getId(), technology));
		}
		return technologyIds.stream()
			.map(technologies::get)
			.filter((technology) -> technology != null)
			.map(Technology::getName)
			.toList();
	}

	private static JobFilter filter(Profile profile, String term) {
		return new JobFilter(single(profile.getLevel()), single(profile.getArea()), single(profile.getWorkMode()),
				single(profile.getContractType()), term);
	}

	private static <T> Set<T> single(T value) {
		return (value == null) ? Set.of() : Set.of(value);
	}

}
