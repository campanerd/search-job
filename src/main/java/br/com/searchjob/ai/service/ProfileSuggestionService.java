package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;
import br.com.searchjob.ai.dto.ProfileSuggestionResponse;
import br.com.searchjob.ai.dto.SuggestedTechnology;
import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.common.text.PromptText;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.repository.ProfileQuery;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Suggests filters and technologies for a profile from the text "what I am looking for"
 * (and the about text of the user). It only suggests: nothing is saved and no technology
 * is created.
 */
@Component
@RequiredArgsConstructor
public class ProfileSuggestionService {

	static final int MAX_TECHNOLOGIES = 15;

	private static final int MAX_NAME_CHARS = 100;

	private final ProfileQuery profileQuery;

	private final UserQuery userQuery;

	private final TechnologyRepository technologyRepository;

	private final AiGateway gateway;

	private final UserAiGateway userGateway;

	private final JsonMapper jsonMapper;

	public ProfileSuggestionResponse suggest(Long userId, Long profileId) {
		Profile profile = this.profileQuery.getProfile(userId, profileId);
		String intent = PromptText.clean(profile.getIntent(), this.gateway.maxInputChars());
		if (intent.isBlank()) {
			throw AiException.unprocessable("Este perfil não tem o texto \"o que eu procuro\". "
					+ "Escreva o que você procura (nível, área, tecnologias, modalidade) e peça a sugestão de novo.");
		}
		User user = this.userQuery.getUser(profile.getUserId());
		String about = PromptText.clean(user.getAbout(), this.gateway.maxInputChars() / 2);

		AiResponse response = this.userGateway.ask(userId, buildRequest(intent, about));
		return parse(response.text());
	}

	private AiRequest buildRequest(String intent, String about) {
		String user = """
				Task: suggest the filters of a job search from what the candidate wrote.
				Answer with this JSON and nothing else:
				{"level": "JUNIOR", "area": "BACKEND", "workMode": "REMOTE", "contractType": "CLT", "technologies": [{"name": "Java", "requirement": "REQUIRED"}]}
				- level is one of: %s. area is one of: %s. workMode is one of: %s. contractType is one of: %s.
				- Use null for a field the text does not say. Do not guess.
				- technologies: only technologies the candidate mentions or clearly implies, at most %d, with the usual name ("Spring Boot", "PostgreSQL").
				- requirement: REQUIRED only if the candidate insists on it; PREFERRED for what the candidate wants or likes; AVOID for what the candidate does not want to work with.

				%s

				%s
				"""
			.formatted(names(Level.class), names(Area.class), names(WorkMode.class), names(ContractType.class),
					MAX_TECHNOLOGIES, PromptText.block("candidate intent", intent),
					PromptText.block("candidate about", about.isBlank() ? "(empty)" : about));
		return new AiRequest(AiPrompts.SYSTEM, user, true);
	}

	private ProfileSuggestionResponse parse(String text) {
		JsonNode root = AiJson.parseObject(this.jsonMapper, text);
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

	private static <E extends Enum<E>> String names(Class<E> type) {
		return Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.joining(", "));
	}

}
