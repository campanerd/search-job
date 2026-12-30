package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;
import br.com.searchjob.ai.dto.JobAnalysisResponse;
import br.com.searchjob.ai.dto.JobRequirement;
import br.com.searchjob.ai.dto.RequirementMatch;
import br.com.searchjob.ai.enums.RequirementKind;
import br.com.searchjob.ai.enums.RequirementStatus;
import br.com.searchjob.ai.model.JobAnalysis;
import br.com.searchjob.ai.repository.JobAnalysisRepository;
import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.common.text.PromptText;
import br.com.searchjob.job.dto.JobDetailResponse;
import br.com.searchjob.job.repository.JobQuery;
import br.com.searchjob.user.dto.UserSkillResponse;
import br.com.searchjob.user.repository.UserSkillQuery;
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
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Requirements of a job. The model reads the description (and the technologies the source
 * gave) once and the list is kept in {@code job_analysis}; the comparison with what the
 * user declared is made every time the analysis is read.
 * <p>
 * No transaction is open while the model is called (the pool has one connection).
 */
@Component
@RequiredArgsConstructor
public class JobAnalysisService {

	static final int MAX_REQUIREMENTS = 30;

	static final int MAX_NAME_CHARS = 100;

	/**
	 * Model column of the analysis made without the model (only the source technologies).
	 */
	static final String SOURCE_MODEL = "source-technologies";

	private static final TypeReference<List<JobRequirement>> REQUIREMENTS = new TypeReference<>() {
	};

	private final JobQuery jobQuery;

	private final JobAnalysisRepository repository;

	private final UserSkillQuery userSkillQuery;

	private final AiGateway gateway;

	private final UserAiGateway userGateway;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	/**
	 * Analyses the job (or reuses the saved analysis) and compares it with the skills of
	 * the user. The AI must be on (503 otherwise) even when a saved analysis exists:
	 * reading the saved one while the AI is off is what {@link #get} is for.
	 * @param refresh true asks the model again even if there is a saved analysis
	 */
	public JobAnalysisResponse analyze(Long jobId, Long userId, boolean refresh) {
		JobDetailResponse job = this.jobQuery.getJobDetail(jobId);
		List<UserSkillResponse> skills = this.userSkillQuery.listUserSkills(userId);
		this.gateway.requireEnabled();
		Optional<JobAnalysis> saved = this.repository.findById(jobId);
		if (saved.isPresent() && !refresh) {
			return respond(saved.get(), skills, true);
		}
		List<JobRequirement> requirements;
		String model;
		String description = PromptText.htmlToText(job.description(), this.gateway.maxInputChars());
		if (description.isBlank() && job.technologies().isEmpty()) {
			throw AiException.unprocessable("Esta vaga não tem descrição nem tecnologias para analisar. "
					+ "Aguarde o detalhe da vaga ser baixado pela sincronização.");
		}
		if (description.isBlank()) {
			// Nothing for the model to read: the technologies of the source are the list
			requirements = job.technologies().stream().map((name) -> sourceTechnology(name)).toList();
			model = SOURCE_MODEL;
		}
		else {
			AiResponse response = this.userGateway.ask(userId, buildRequest(job, description));
			requirements = withSourceTechnologies(parseRequirements(response.text()), job.technologies());
			model = PromptText.cut(response.model(), 100);
		}
		JobAnalysis analysis = save(saved, jobId, requirements, model);
		return respond(analysis, skills, false);
	}

	/** The saved analysis compared with the user; 404 if the job was not analysed yet. */
	public JobAnalysisResponse get(Long jobId, Long userId) {
		this.jobQuery.getJob(jobId);
		List<UserSkillResponse> skills = this.userSkillQuery.listUserSkills(userId);
		JobAnalysis analysis = this.repository.findById(jobId)
			.orElseThrow(() -> AiException
				.notFound("Esta vaga ainda não foi analisada. Peça a análise com POST /jobs/" + jobId + "/analysis."));
		return respond(analysis, skills, true);
	}

	/** The requirements saved for a job, if it was analysed. */
	public Optional<List<JobRequirement>> savedRequirements(Long jobId) {
		return this.repository.findById(jobId).map(this::readRequirements);
	}

	private AiRequest buildRequest(JobDetailResponse job, String description) {
		String technologies = job.technologies().isEmpty() ? "(none)" : String.join(", ", job.technologies());
		String user = """
				Task: list the requirements of the job posting below.
				Answer with this JSON and nothing else:
				{"requirements": [{"name": "...", "kind": "TECHNOLOGY", "required": true}]}
				- name: short (up to 5 words), as the posting names it. Examples: "Java", "Spring Boot", "PostgreSQL", "Inglês intermediário", "2 anos com APIs REST".
				- kind: TECHNOLOGY for languages, frameworks, libraries, databases, cloud and tools; LANGUAGE for spoken languages; EXPERIENCE for time or area of experience; OTHER for anything else (degree, certification, soft skill).
				- required: true only when the posting says the item is mandatory; false for "diferencial", "desejável", "nice to have" or when it does not say.
				- At most %d items, no repeats. Use only what the posting says; do not add items from your own knowledge.

				%s

				%s

				%s
				"""
			.formatted(MAX_REQUIREMENTS, PromptText.block("job title", PromptText.clean(job.title(), 300)),
					PromptText.block("job technologies listed by the source", technologies),
					PromptText.block("job description", description));
		return new AiRequest(AiPrompts.SYSTEM, user, true);
	}

	private List<JobRequirement> parseRequirements(String text) {
		JsonNode root = AiJson.parseObject(this.jsonMapper, text);
		JsonNode list = root.get("requirements");
		if (list == null || !list.isArray()) {
			throw AiException.invalidResponse("faltou a lista de requisitos");
		}
		List<JobRequirement> requirements = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (JsonNode item : AiJson.items(list)) {
			if (!item.isObject() || requirements.size() >= MAX_REQUIREMENTS) {
				continue;
			}
			String name = AiJson.text(item.get("name"), MAX_NAME_CHARS);
			if (name == null || !seen.add(NameMatcher.normalize(name))) {
				continue;
			}
			RequirementKind kind = AiJson.enumValue(RequirementKind.class, item.get("kind"));
			JsonNode required = item.get("required");
			requirements.add(new JobRequirement(name, (kind != null) ? kind : RequirementKind.OTHER,
					required != null && required.isBoolean() && required.booleanValue()));
		}
		return requirements;
	}

	// The technologies of the source are certain, so they always are in the list
	private static List<JobRequirement> withSourceTechnologies(List<JobRequirement> found, List<String> technologies) {
		List<JobRequirement> all = new ArrayList<>(found);
		Set<String> seen = new HashSet<>();
		found.forEach((requirement) -> seen.add(NameMatcher.normalize(requirement.name())));
		for (String name : technologies) {
			if (seen.add(NameMatcher.normalize(name)) && all.size() < MAX_REQUIREMENTS) {
				all.add(sourceTechnology(name));
			}
		}
		return all;
	}

	private static JobRequirement sourceTechnology(String name) {
		return new JobRequirement(PromptText.cut(name, MAX_NAME_CHARS), RequirementKind.TECHNOLOGY, false);
	}

	private JobAnalysis save(Optional<JobAnalysis> saved, Long jobId, List<JobRequirement> requirements, String model) {
		String json;
		try {
			json = this.jsonMapper.writeValueAsString(requirements);
		}
		catch (JacksonException ex) {
			throw new IllegalStateException("Could not write the requirements", ex);
		}
		LocalDateTime now = LocalDateTime.now(this.clock).truncatedTo(ChronoUnit.MILLIS);
		JobAnalysis analysis = saved.orElseGet(() -> new JobAnalysis(jobId, json, model, now));
		analysis.replace(json, model, now);
		return this.repository.save(analysis);
	}

	private List<JobRequirement> readRequirements(JobAnalysis analysis) {
		try {
			return this.jsonMapper.readValue(analysis.getRequirements(), REQUIREMENTS);
		}
		catch (JacksonException ex) {
			throw new IllegalStateException("The saved analysis of job " + analysis.getJobId() + " is unreadable", ex);
		}
	}

	private JobAnalysisResponse respond(JobAnalysis analysis, List<UserSkillResponse> skills, boolean cached) {
		List<RequirementMatch> matches = readRequirements(analysis).stream()
			.map((requirement) -> compare(requirement, skills))
			.toList();
		int have = count(matches, RequirementStatus.HAVE);
		int missing = count(matches, RequirementStatus.MISSING);
		return new JobAnalysisResponse(analysis.getJobId(), analysis.getModel(), analysis.getCreatedAt(), cached,
				new JobAnalysisResponse.Counts(have, missing, matches.size() - have - missing), matches);
	}

	/**
	 * HAVE when the user has a skill with that name (the level comes from the skill; the
	 * highest one if two match); otherwise MISSING for a technology and UNKNOWN for the
	 * other kinds.
	 */
	static RequirementMatch compare(JobRequirement requirement, List<UserSkillResponse> skills) {
		Optional<UserSkillResponse> skill = skills.stream()
			.filter((candidate) -> NameMatcher.matches(candidate.name(), requirement.name()))
			.max(Comparator.comparing(UserSkillResponse::level));
		if (skill.isPresent()) {
			return new RequirementMatch(requirement.name(), requirement.kind(), requirement.required(),
					RequirementStatus.HAVE, skill.get().level());
		}
		RequirementStatus status = (requirement.kind() == RequirementKind.TECHNOLOGY) ? RequirementStatus.MISSING
				: RequirementStatus.UNKNOWN;
		return new RequirementMatch(requirement.name(), requirement.kind(), requirement.required(), status, null);
	}

	private static int count(List<RequirementMatch> matches, RequirementStatus status) {
		return (int) matches.stream().filter((match) -> match.status() == status).count();
	}

}
