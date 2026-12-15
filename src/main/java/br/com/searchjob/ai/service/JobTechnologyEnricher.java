package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;
import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.common.text.PromptText;
import br.com.searchjob.job.enums.EnrichmentMethod;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobEnrichment;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobEnrichmentRepository;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobRepository.Recency;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.repository.ProfileJobSearch;
import br.com.searchjob.profile.repository.ProfileRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Last resort to give technologies to a job: the model reads the text of the job
 * (enrichment method AI) and the technologies it names are linked, when the text pass
 * (method TEXT) found none. The sync calls it once per execution, after the reading of
 * the descriptions.
 * <p>
 * Which jobs: active, with a description, with no {@code job_technology} row, already
 * read by the text pass (mark TEXT, so the cheap reading comes first and no quota is
 * spent on a job it has not seen), no AI mark, published in the last {@code maxAgeDays}
 * days (a job with no publication date counts by its sync date) and that pass the
 * attribute filters of at least one profile (level, area, work mode and the others, the
 * same rules as the job search of the profile, see
 * {@link ProfileJobSearch#matchingJobIds}: a job with an empty field is not cut). Newest
 * first, at most {@code maxJobs} calls to the model.
 * <p>
 * What goes to the model: only the title and the text of the description of the job, in
 * delimited blocks (the system message says they are data, never orders). Nothing of the
 * profiles, the skills or the users. What comes back is never trusted: it must be a JSON
 * object with a short list of names, and only names that already exist in the
 * {@code technology} table (ignoring case and accents) are linked; the others are dropped
 * and nothing is created. Known limitation: the comparison is by equality, so a name the
 * model writes differently from the table ("NodeJS" for "Node.js", "Springboot" for
 * "Spring Boot", "Postgres" for "PostgreSQL") is lost, and the job is marked anyway.
 * <p>
 * Pieces of the text that are an e-mail or a web address are dropped before sending (no
 * contact of a recruiter goes to the provider).
 * <p>
 * A job is tried once. A valid answer (even with no technology in it) is marked in
 * {@code job_enrichment}, so the next run does not ask again. An answer that cannot be
 * used leaves the job unmarked and the loop goes on, but after
 * {@value #MAX_CONSECUTIVE_FAILURES} in a row it stops (to not spend the quota for
 * nothing). If the AI is off, has no key, refuses (429, the daily limit of the app or of
 * the provider) or fails (502/503), the loop stops at once and nothing is marked: this
 * never throws, it tells in {@link Result#stopped()}.
 * <p>
 * No transaction is open while the model is called (the pool has one connection): the job
 * is read in a short transaction, the model is asked with none, and the links and the
 * mark are written in another short one.
 */
@Component
@RequiredArgsConstructor
public class JobTechnologyEnricher {

	private static final Logger log = LoggerFactory.getLogger(JobTechnologyEnricher.class);

	/** A list longer than this is not a real answer for one job posting. */
	static final int MAX_TECHNOLOGIES = 40;

	static final int MAX_NAME_CHARS = 100;

	static final int MAX_TITLE_CHARS = 300;

	/** Answers that cannot be used, in a row, that stop the loop. */
	static final int MAX_CONSECUTIVE_FAILURES = 3;

	/** SQLite limits the variables of a query (about 999): ids go in blocks. */
	static final int CHUNK_SIZE = 500;

	/**
	 * The raw text is cut to this many times the limit of the model before the tags go.
	 */
	private static final int HTML_FACTOR = 4;

	private final JobRepository jobRepository;

	private final JobTechnologyRepository jobTechnologyRepository;

	private final JobEnrichmentRepository enrichmentRepository;

	private final TechnologyRepository technologyRepository;

	private final ProfileRepository profileRepository;

	private final ProfileJobSearch profileJobSearch;

	private final AiGateway gateway;

	private final JsonMapper jsonMapper;

	private final TransactionTemplate transactions;

	private final Clock clock;

	/**
	 * What one call of {@link #enrich} did.
	 *
	 * @param jobsRead jobs the model answered for with a valid answer (all of them
	 * marked)
	 * @param jobsLinked of those, the ones that got at least one technology
	 * @param failures jobs whose answer or write could not be used (not marked)
	 * @param stopped why the step stopped before the end, in English; null if it did not
	 */
	public record Result(int jobsRead, int jobsLinked, int failures, String stopped) {

		static Result stopped(String reason) {
			return new Result(0, 0, 0, reason);
		}

	}

	/**
	 * Runs the step. Never throws because of the model: see the class comment.
	 * @param maxJobs most jobs to ask the model about (at least 1)
	 * @param maxAgeDays only jobs published in this many days (at least 1)
	 */
	public Result enrich(int maxJobs, int maxAgeDays) {
		try {
			this.gateway.requireEnabled();
		}
		catch (AiException ex) {
			return Result.stopped(reason(ex));
		}
		List<Long> candidates = candidates(LocalDateTime.now(this.clock).minusDays(maxAgeDays));
		if (candidates.isEmpty()) {
			return new Result(0, 0, 0, null);
		}
		Names names = new Names(this.technologyRepository.findAll());
		if (names.isEmpty()) {
			// Nothing could be linked, so nothing is asked and nothing is marked
			return new Result(0, 0, 0, null);
		}
		int calls = 0;
		int read = 0;
		int linked = 0;
		int failures = 0;
		int inARow = 0;
		for (Long jobId : candidates) {
			if (calls >= maxJobs) {
				break;
			}
			AiRequest request = this.transactions.execute((status) -> buildRequest(jobId));
			if (request == null) {
				// Changed since the choice (or the text is empty): not asked, not marked
				continue;
			}
			calls++;
			AiResponse response;
			try {
				response = this.gateway.ask(request);
			}
			catch (AiException ex) {
				log.warn("AI technology reading stopped at job {}: {}", jobId, ex.getStatus());
				return new Result(read, linked, failures, reason(ex));
			}
			catch (RuntimeException ex) {
				log.warn("AI call for job {} failed: {}", jobId, ex.toString());
				failures++;
				inARow++;
				if (inARow >= MAX_CONSECUTIVE_FAILURES) {
					return new Result(read, linked, failures, tooManyFailures());
				}
				continue;
			}
			try {
				Set<Long> technologyIds = parse(response.text(), names);
				Integer written = this.transactions.execute((status) -> write(jobId, technologyIds));
				if (written != null) {
					read++;
					if (written > 0) {
						linked++;
					}
				}
				inARow = 0;
			}
			catch (RuntimeException ex) {
				log.warn("Could not use the AI answer for job {}: {}", jobId, ex.toString());
				failures++;
				inARow++;
				if (inARow >= MAX_CONSECUTIVE_FAILURES) {
					return new Result(read, linked, failures, tooManyFailures());
				}
			}
		}
		return new Result(read, linked, failures, null);
	}

	/**
	 * The ids of the jobs to ask about, newest first: the jobs that match some profile
	 * and the rules of the class comment. The profile search runs in transactions of its
	 * own, before any call to the model.
	 */
	private List<Long> candidates(LocalDateTime since) {
		Set<Long> matching = new LinkedHashSet<>();
		for (Profile profile : this.profileRepository.findAll()) {
			matching.addAll(this.profileJobSearch.matchingJobIds(profile.getId(), since));
		}
		List<Long> all = new ArrayList<>(matching);
		List<Recency> unread = new ArrayList<>();
		for (int start = 0; start < all.size(); start += CHUNK_SIZE) {
			unread.addAll(this.jobRepository.findWithoutTechnologiesAmong(EnrichmentMethod.TEXT, EnrichmentMethod.AI,
					all.subList(start, Math.min(start + CHUNK_SIZE, all.size()))));
		}
		return unread.stream()
			.sorted(Comparator.comparing(Recency::getRecency, Comparator.reverseOrder())
				.thenComparing(Recency::getId, Comparator.reverseOrder()))
			.map(Recency::getId)
			.toList();
	}

	/**
	 * Checks the job again (it may have changed since the choice) and builds the request
	 * with its title and text, or null if it must not be asked now.
	 */
	private AiRequest buildRequest(Long jobId) {
		Job job = this.jobRepository.findById(jobId).orElse(null);
		if (job == null || !job.isActive() || job.getDescription() == null || job.getDescription().isEmpty()
				|| !this.jobTechnologyRepository.findByJobId(jobId).isEmpty()
				|| this.enrichmentRepository.existsByJobIdAndMethod(jobId, EnrichmentMethod.AI)) {
			return null;
		}
		String text = toText(job.getDescription());
		if (text.isBlank()) {
			return null;
		}
		String user = """
				Task: list the technologies named in the job posting below.
				Answer with this JSON and nothing else:
				{"technologies": ["<name>", "<name>"]}
				- Technologies are programming languages, frameworks, libraries, databases, cloud platforms and tools.
				- Write each name in its usual official form (for example "Node.js", "PostgreSQL", ".NET", "JavaScript"), one item per technology, no repeats. Do not translate names.
				- Use only what the posting says; do not add technologies from your own knowledge. Do not list spoken languages, degrees, soft skills or methodologies.
				- At most %d items. If the posting names none, answer {"technologies": []}.

				%s

				%s
				"""
			.formatted(MAX_TECHNOLOGIES,
					PromptText.block("job title", PromptText.clean(job.getTitle(), MAX_TITLE_CHARS)),
					PromptText.block("job description", text));
		return new AiRequest(AiPrompts.SYSTEM, user, true);
	}

	private String toText(String html) {
		int max = this.gateway.maxInputChars();
		String text = PromptText.htmlToText(limitTags(PromptText.cut(html, max * HTML_FACTOR)), max);
		return withoutAddresses(text);
	}

	/**
	 * Drops the pieces of the text (between spaces) that are an e-mail or a web address
	 * ("@", "://" or "www."), so no contact of a recruiter goes to the provider. The line
	 * breaks stay. A domain written with no "www." or scheme is not recognized.
	 */
	static String withoutAddresses(String text) {
		StringBuilder kept = new StringBuilder();
		String[] lines = text.split("\n", -1);
		for (int i = 0; i < lines.length; i++) {
			if (i > 0) {
				kept.append('\n');
			}
			boolean first = true;
			for (String piece : lines[i].split(" ")) {
				String lower = piece.toLowerCase(Locale.ROOT);
				if (lower.contains("@") || lower.contains("://") || lower.contains("www.")) {
					continue;
				}
				if (!first) {
					kept.append(' ');
				}
				kept.append(piece);
				first = false;
			}
		}
		return kept.toString().strip();
	}

	/**
	 * The ids of the technologies the answer names that exist in the table. Throws
	 * {@link AiException} if the answer is not what was asked.
	 */
	private Set<Long> parse(String text, Names names) {
		JsonNode root = AiJson.parseObject(this.jsonMapper, text);
		JsonNode list = root.get("technologies");
		if (list == null || !list.isArray()) {
			throw AiException.invalidResponse("faltou a lista de tecnologias");
		}
		if (list.size() > MAX_TECHNOLOGIES) {
			throw AiException.invalidResponse("a lista de tecnologias veio grande demais");
		}
		Set<Long> ids = new LinkedHashSet<>();
		for (JsonNode item : AiJson.items(list)) {
			String name = AiJson.text(item, MAX_NAME_CHARS);
			if (name == null) {
				continue;
			}
			Long id = names.idOf(name);
			if (id != null) {
				ids.add(id);
			}
		}
		return ids;
	}

	/**
	 * Writes the links and the AI mark. The job is checked again: it may have been
	 * deleted or have got technologies since the request was built (then nothing is
	 * written and the answer does not count). With no job_technology row the ids are new,
	 * so a plain save is enough.
	 * @return how many technologies were linked, or null if nothing was written
	 */
	private Integer write(Long jobId, Set<Long> technologyIds) {
		if (!this.jobRepository.existsById(jobId) || !this.jobTechnologyRepository.findByJobId(jobId).isEmpty()) {
			return null;
		}
		for (Long technologyId : technologyIds) {
			this.jobTechnologyRepository.save(new JobTechnology(jobId, technologyId));
		}
		this.enrichmentRepository
			.save(new JobEnrichment(jobId, EnrichmentMethod.AI, technologyIds.size(), LocalDateTime.now(this.clock)));
		return technologyIds.size();
	}

	/**
	 * Fixed English text for the sync message: the Portuguese one is for the end user.
	 */
	private static String reason(AiException ex) {
		if (ex.getStatus() == HttpStatus.SERVICE_UNAVAILABLE) {
			return "the AI is off or has no key (ai.enabled and AI_API_KEY)";
		}
		if (ex.getStatus() == HttpStatus.TOO_MANY_REQUESTS) {
			return "the AI limit was reached (daily limit of the app or rate limit of the provider)";
		}
		return "the AI provider failed or did not answer";
	}

	private static String tooManyFailures() {
		return MAX_CONSECUTIVE_FAILURES + " answers in a row could not be used";
	}

	/**
	 * Turns into a space every less-than sign that has no greater-than sign anywhere
	 * after it, in one pass (run it after cutting the HTML, so a cut in the middle of a
	 * tag is covered). The tag patterns of {@link PromptText} look for the closing sign
	 * from each opening one: when there is one they stop at it, however far (a long
	 * tracking link or an inline image is a real tag and is dropped whole), but with many
	 * openings and no closing sign at all they take a time that grows with the square of
	 * the text. (Same rule as the reading of descriptions in the sync, which cannot be
	 * imported here: {@code ai} does not depend on {@code sync}.)
	 */
	static String limitTags(String html) {
		char[] chars = html.toCharArray();
		int nextClose = -1;
		for (int i = chars.length - 1; i >= 0; i--) {
			if (chars[i] == '>') {
				nextClose = i;
			}
			else if (chars[i] == '<' && nextClose < 0) {
				chars[i] = ' ';
			}
		}
		return new String(chars);
	}

	/** The technology table by name, ignoring case and accents. */
	private static final class Names {

		private final Map<String, Long> idByName = new HashMap<>();

		Names(List<Technology> technologies) {
			for (Technology technology : technologies) {
				this.idByName.putIfAbsent(NameMatcher.normalize(technology.getName()), technology.getId());
			}
		}

		boolean isEmpty() {
			return this.idByName.isEmpty();
		}

		Long idOf(String name) {
			return this.idByName.get(NameMatcher.normalize(name));
		}

	}

}
