package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.dto.ProfileSuggestionResponse;
import br.com.searchjob.ai.dto.ResumeSuggestionResponse;
import br.com.searchjob.ai.dto.SuggestedTechnology;
import br.com.searchjob.common.text.PromptText;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.enums.WorkMode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * Suggests a profile from a résumé. The résumé is personal data: it is read in memory,
 * loses the contact data before it goes to the model, and is never saved or logged.
 */
@Service
@RequiredArgsConstructor
public class ResumeSuggestionService {

	private static final int MAX_TEXT_CHARS = 30_000;

	private static final int MIN_TEXT_CHARS = 50;

	private static final int MAX_SUMMARY_CHARS = 1000;

	private final PdfTextReader pdfReader;

	private final AiGateway gateway;

	private final UserAiGateway userGateway;

	private final ProfileSuggestionParser parser;

	private final JsonMapper jsonMapper;

	public ResumeSuggestionResponse suggestFromPdf(Long userId, byte[] pdf) {
		this.gateway.requireEnabled();
		return suggest(userId, this.pdfReader.read(pdf));
	}

	public ResumeSuggestionResponse suggestFromText(Long userId, String text) {
		this.gateway.requireEnabled();
		return suggest(userId, text);
	}

	private ResumeSuggestionResponse suggest(Long userId, String text) {
		// masks before the last cut, so half of an e-mail is not left at the end
		String resume = PromptText.cut(ContactMasker.mask(PromptText.clean(text, MAX_TEXT_CHARS)),
				this.gateway.maxInputChars());
		if (resume.length() < MIN_TEXT_CHARS) {
			throw AiException.unprocessable("O currículo tem pouco texto para sugerir um perfil.");
		}
		JsonNode root = AiJson.parseObject(this.jsonMapper, this.userGateway.ask(userId, buildRequest(resume)).text());
		ProfileSuggestionResponse filters = this.parser.parse(root);
		String summary = AiJson.text(root.get("summary"), MAX_SUMMARY_CHARS);
		return new ResumeSuggestionResponse(filters.level(), filters.area(), filters.workMode(), filters.contractType(),
				filters.technologies().stream().map(ResumeSuggestionService::preferred).toList(),
				(summary != null) ? ContactMasker.mask(summary) : null);
	}

	// a required technology takes jobs out of the search: only the person decides that
	private static SuggestedTechnology preferred(SuggestedTechnology technology) {
		return new SuggestedTechnology(technology.name(), Requirement.PREFERRED, technology.technologyId());
	}

	private static AiRequest buildRequest(String resume) {
		String user = """
				Task: from the résumé below, suggest the filters of a job search for this candidate.
				Answer with this JSON and nothing else:
				{"level": "JUNIOR", "area": "BACKEND", "workMode": null, "contractType": null, "technologies": [{"name": "Java"}], "summary": "..."}
				- level is one of: %s. area is one of: %s. workMode is one of: %s. contractType is one of: %s.
				- level: the next job that fits the experience the résumé shows (a student without experience is INTERN or JUNIOR).
				- workMode and contractType: only if the candidate says what they want. Use null for what the résumé does not say. Do not guess.
				- technologies: only the ones written in the résumé, at most %d, the most used first, with the usual name ("Spring Boot", "PostgreSQL").
				- summary: 2 to 4 sentences in Brazilian Portuguese, first person, only with facts of the résumé (studies, experience, projects). No names of people, contacts, addresses or documents.
				- %s marks data that was removed on purpose: ignore it.

				%s
				"""
			.formatted(ProfileSuggestionParser.names(Level.class), ProfileSuggestionParser.names(Area.class),
					ProfileSuggestionParser.names(WorkMode.class), ProfileSuggestionParser.names(ContractType.class),
					ProfileSuggestionParser.MAX_TECHNOLOGIES, ContactMasker.MARK, PromptText.block("resume", resume));
		return new AiRequest(AiPrompts.SYSTEM, user, true);
	}

}
