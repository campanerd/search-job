package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;
import br.com.searchjob.ai.dto.ProfileSuggestionResponse;
import br.com.searchjob.common.text.PromptText;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.repository.ProfileQuery;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Suggests filters and technologies for a profile from the text "what I am looking for"
 * (and the about text of the user). It only suggests: nothing is saved and no technology
 * is created.
 */
@Component
@RequiredArgsConstructor
public class ProfileSuggestionService {

	private final ProfileQuery profileQuery;

	private final UserQuery userQuery;

	private final ProfileSuggestionParser parser;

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
		return this.parser.parse(AiJson.parseObject(this.jsonMapper, response.text()));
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
			.formatted(ProfileSuggestionParser.names(Level.class), ProfileSuggestionParser.names(Area.class),
					ProfileSuggestionParser.names(WorkMode.class), ProfileSuggestionParser.names(ContractType.class),
					ProfileSuggestionParser.MAX_TECHNOLOGIES, PromptText.block("candidate intent", intent),
					PromptText.block("candidate about", about.isBlank() ? "(empty)" : about));
		return new AiRequest(AiPrompts.SYSTEM, user, true);
	}

}
