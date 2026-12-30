package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;
import br.com.searchjob.ai.dto.AnswerRequest;
import br.com.searchjob.ai.dto.AnswerResponse;
import br.com.searchjob.ai.dto.JobRequirement;
import br.com.searchjob.ai.enums.RequirementKind;
import br.com.searchjob.ai.model.ApplicationAnswer;
import br.com.searchjob.ai.repository.ApplicationAnswerRepository;
import br.com.searchjob.ai.client.AiProperties;
import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.common.text.PromptText;
import br.com.searchjob.job.dto.JobDetailResponse;
import br.com.searchjob.job.repository.JobQuery;
import br.com.searchjob.user.dto.UserSkillResponse;
import br.com.searchjob.user.repository.UserQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Drafts of answers to the questions of a company form.
 * <p>
 * By default the draft adapts to what the job asks for, as if the candidate knew it (a
 * decision of the project owner); the safeguard is {@code undeclaredClaims}: everything
 * the draft says that the user did not declare. The service computes that list itself (it
 * does not trust the model for it): the claims the model lists, plus any technology or
 * language of the job that the text of the answer mentions, minus what the user declared
 * (skills, technologies of the profiles, the about text). With {@code onlyDeclared} the
 * model is told to claim nothing else; the list is computed anyway.
 */
@Component
@RequiredArgsConstructor
public class ApplicationAnswerService {

	static final int MAX_CLAIMS = 40;

	static final int MAX_CLAIM_CHARS = 100;

	static final int MAX_ANSWER_CHARS = 8000;

	static final int MAX_QUESTION_CHARS = 2000;

	private static final int MAX_USER_TEXT_CHARS = 4000;

	private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
	};

	private final UserQuery userQuery;

	private final JobQuery jobQuery;

	private final DeclaredKnowledgeLoader declaredLoader;

	private final JobAnalysisService analysisService;

	private final ApplicationAnswerRepository repository;

	private final AiGateway gateway;

	private final UserAiGateway userGateway;

	private final AiProperties properties;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public AnswerResponse createAnswer(Long userId, Long jobId, AnswerRequest request) {
		JobDetailResponse job = this.jobQuery.getJobDetail(jobId);
		DeclaredKnowledge declared = this.declaredLoader.load(userId);
		this.gateway.requireEnabled();
		String question = PromptText.clean(request.question(), MAX_QUESTION_CHARS);
		if (question.isEmpty()) {
			throw AiException.badRequest("A pergunta não pode ficar em branco.");
		}
		if (this.repository.countByUserIdAndJobId(userId, jobId) >= this.properties.maxAnswersPerJob()) {
			throw AiException.conflict("Esta vaga já tem " + this.properties.maxAnswersPerJob()
					+ " rascunhos salvos. Apague algum antes de gerar outro.");
		}
		boolean onlyDeclared = Boolean.TRUE.equals(request.onlyDeclared());
		List<JobRequirement> requirements = this.analysisService.savedRequirements(jobId).orElse(List.of());

		AiResponse response = this.userGateway.ask(userId,
				buildRequest(question, onlyDeclared, job, requirements, declared));

		JsonNode root = AiJson.parseObject(this.jsonMapper, response.text());
		String answer = AiJson.text(root.get("answer"), MAX_ANSWER_CHARS);
		if (answer == null) {
			throw AiException.invalidResponse("faltou o texto da resposta");
		}
		List<String> claims = new ArrayList<>();
		for (JsonNode item : AiJson.items(root.get("claims"))) {
			String claim = AiJson.text(item, MAX_CLAIM_CHARS);
			if (claim != null && claims.size() < MAX_CLAIMS) {
				claims.add(claim);
			}
		}
		List<String> undeclared = undeclaredClaims(answer, claims, jobNames(job, requirements), declared);

		LocalDateTime now = LocalDateTime.now(this.clock).truncatedTo(ChronoUnit.MILLIS);
		ApplicationAnswer saved = this.repository
			.save(new ApplicationAnswer(userId, jobId, question, answer, write(undeclared), now));
		return AnswerResponse.from(saved, undeclared);
	}

	/** Drafts of the user for the job, newest first. */
	public List<AnswerResponse> list(Long userId, Long jobId) {
		this.userQuery.getUser(userId);
		this.jobQuery.getJob(jobId);
		return this.repository.findByUserIdAndJobIdOrderByCreatedAtDescIdDesc(userId, jobId)
			.stream()
			.map((answer) -> AnswerResponse.from(answer, read(answer.getUndeclaredClaims())))
			.toList();
	}

	public void delete(Long userId, Long jobId, Long answerId) {
		this.userQuery.getUser(userId);
		this.jobQuery.getJob(jobId);
		ApplicationAnswer answer = this.repository.findByIdAndUserIdAndJobId(answerId, userId, jobId)
			.orElseThrow(() -> AiException.notFound("Rascunho " + answerId + " não encontrado."));
		this.repository.delete(answer);
	}

	/**
	 * What the draft says that the user did not declare. Candidates: the claims the model
	 * listed and the technologies or languages of the job that the answer mentions. A
	 * candidate that matches no skill, no technology of the profile and is not in the
	 * about text is undeclared. Repeats (same name without case or accents) count once.
	 */
	static List<String> undeclaredClaims(String answer, List<String> claims, List<String> jobNames,
			DeclaredKnowledge declared) {
		Map<String, String> candidates = new LinkedHashMap<>();
		for (String claim : claims) {
			candidates.putIfAbsent(NameMatcher.normalize(claim), claim);
		}
		for (String name : jobNames) {
			if (NameMatcher.mentions(answer, name)) {
				candidates.putIfAbsent(NameMatcher.normalize(name), name);
			}
		}
		return candidates.values().stream().filter((name) -> !declared.declares(name)).toList();
	}

	// Technologies and languages the job asks for: the text of the answer is checked
	// against them
	private static List<String> jobNames(JobDetailResponse job, List<JobRequirement> requirements) {
		Set<String> seen = new HashSet<>();
		List<String> names = new ArrayList<>();
		for (JobRequirement requirement : requirements) {
			if ((requirement.kind() == RequirementKind.TECHNOLOGY || requirement.kind() == RequirementKind.LANGUAGE)
					&& seen.add(NameMatcher.normalize(requirement.name()))) {
				names.add(requirement.name());
			}
		}
		for (String technology : job.technologies()) {
			if (seen.add(NameMatcher.normalize(technology))) {
				names.add(technology);
			}
		}
		return names;
	}

	private AiRequest buildRequest(String question, boolean onlyDeclared, JobDetailResponse job,
			List<JobRequirement> requirements, DeclaredKnowledge declared) {
		int max = this.gateway.maxInputChars();
		String mode = onlyDeclared
				? "Mention ONLY technologies, tools and experiences that appear in the candidate data. Never claim anything that is not there. If the job asks for something the candidate did not declare, do not mention it."
				: "Adapt the answer to what the job asks for: you may write as if the candidate knows the technologies and requirements of the job. The app marks what the candidate did not declare, so the candidate confirms it before sending.";
		String user = """
				Task: write a draft of the answer to the QUESTION below, as the candidate, in first person.
				Write in the language of the question (Brazilian Portuguese if unsure). Be concrete and concise: up to about 150 words, unless the question asks for more. Do not invent employers, dates, degrees or numbers.
				%s
				Answer with this JSON and nothing else:
				{"answer": "the draft text", "claims": ["every technology, tool, language or specific experience that the draft says the candidate has"]}

				%s

				%s

				%s

				%s

				%s

				%s
				"""
			.formatted(mode, PromptText.block("question", question),
					PromptText.block("job title", PromptText.clean(job.title(), 300)),
					PromptText.block("job requirements", requirementsText(job, requirements)),
					PromptText.block("job description",
							PromptText.htmlToText(job.description(), Math.max(200, max / 2))),
					PromptText.block("candidate skills", skillsText(declared)),
					PromptText.block("candidate about", textOrEmpty(declared.about(), MAX_USER_TEXT_CHARS)));
		return new AiRequest(AiPrompts.SYSTEM, user, true);
	}

	private static String requirementsText(JobDetailResponse job, List<JobRequirement> requirements) {
		List<String> lines = new ArrayList<>();
		for (JobRequirement requirement : requirements) {
			lines.add("- " + requirement.name() + " (" + requirement.kind()
					+ (requirement.required() ? ", required" : "") + ")");
		}
		if (lines.isEmpty()) {
			job.technologies().forEach((technology) -> lines.add("- " + technology + " (TECHNOLOGY)"));
		}
		return lines.isEmpty() ? "(none)" : String.join("\n", lines);
	}

	private static String skillsText(DeclaredKnowledge declared) {
		List<String> lines = new ArrayList<>();
		for (UserSkillResponse skill : declared.skills()) {
			lines.add("- " + skill.name() + " (" + skill.level() + ")");
		}
		declared.profileTechnologies().forEach((name) -> lines.add("- " + name + " (profile)"));
		return lines.isEmpty() ? "(none declared)" : lines.stream().distinct().collect(Collectors.joining("\n"));
	}

	private static String textOrEmpty(String text, int max) {
		String clean = PromptText.clean(text, max);
		return clean.isEmpty() ? "(empty)" : clean;
	}

	private String write(List<String> values) {
		try {
			return this.jsonMapper.writeValueAsString(values);
		}
		catch (JacksonException ex) {
			throw new IllegalStateException("Could not write the claims", ex);
		}
	}

	private List<String> read(String json) {
		try {
			return this.jsonMapper.readValue(json, STRINGS);
		}
		catch (JacksonException ex) {
			throw new IllegalStateException("The saved claims are unreadable", ex);
		}
	}

}
