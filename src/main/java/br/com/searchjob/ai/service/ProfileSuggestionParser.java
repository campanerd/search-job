package br.com.searchjob.ai.service;

import br.com.searchjob.ai.dto.ProfileSuggestionResponse;
import br.com.searchjob.ai.dto.SuggestedTechnology;
import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads the filters and technologies the model suggested. What is not one of our values
 * becomes null; a technology we do not have comes without an id.
 */
@Component
@RequiredArgsConstructor
class ProfileSuggestionParser {

	static final int MAX_TECHNOLOGIES = 15;

	private static final int MAX_NAME_CHARS = 100;

	private final TechnologyRepository technologyRepository;

	ProfileSuggestionResponse parse(JsonNode root) {
		List<SuggestedTechnology> technologies = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (JsonNode item : AiJson.items(root.get("technologies"))) {
			if (!item.isObject() || technologies.size() >= MAX_TECHNOLOGIES) {
				continue;
			}
			String name = AiJson.text(item.get("name"), MAX_NAME_CHARS);
			if (name == null || !seen.add(NameMatcher.normalize(name))) {
				continue;
			}
			Requirement requirement = AiJson.enumValue(Requirement.class, item.get("requirement"));
			Optional<Technology> known = this.technologyRepository.findByNameIgnoreCase(name);
			technologies.add(new SuggestedTechnology(known.map(Technology::getName).orElse(name),
					(requirement != null) ? requirement : Requirement.PREFERRED,
					known.map(Technology::getId).orElse(null)));
		}
		return new ProfileSuggestionResponse(AiJson.enumValue(Level.class, root.get("level")),
				AiJson.enumValue(Area.class, root.get("area")), AiJson.enumValue(WorkMode.class, root.get("workMode")),
				AiJson.enumValue(ContractType.class, root.get("contractType")), technologies);
	}

	static <E extends Enum<E>> String names(Class<E> type) {
		return Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.joining(", "));
	}

}
