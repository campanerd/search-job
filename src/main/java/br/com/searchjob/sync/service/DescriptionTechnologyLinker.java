package br.com.searchjob.sync.service;

import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.common.text.PromptText;
import br.com.searchjob.job.enums.EnrichmentMethod;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobEnrichment;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobEnrichmentRepository;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Links to a job the technologies its description mentions (enrichment method TEXT, no
 * AI). Most sources do not bring technologies, so without this the search by profile has
 * nothing to compare and a REQUIRED technology cuts nothing.
 * <p>
 * Rules:
 * <ul>
 * <li>Only technologies that already exist in the {@code technology} table are linked;
 * this class never creates one (a text has too many capitalized words that are not
 * technologies).</li>
 * <li>A job is read only if it has a description (not blank) and <b>no</b>
 * {@code job_technology} row: when the source brought technologies, they are the truth
 * and the text is not read.</li>
 * <li>The reading is marked in {@code job_enrichment} (method TEXT), even when nothing
 * was found, and a marked job is not read again. The exception is {@code force}, used
 * when the detail of the job has just written a new description: it reads again and
 * replaces the mark (it still does nothing if the job already has technologies).</li>
 * <li>A job without description is not marked: it is read when the detail arrives.</li>
 * </ul>
 * <p>
 * How a name is found in the text: see {@link NameMatcher#mentions}. The words of the
 * name must appear together and in order, ignoring case and accents, and a word is never
 * cut ("Java" is not in "JavaScript", "SQL" is not in "MySQL"). Consequences, all on
 * purpose: "Spring Boot" in the text links both "Spring" and "Spring Boot", "React
 * Native" links "React" and "React Native" (but "React" alone does not link "React
 * Native"), and a name of one or two letters ("Go", "R") is never found in a text because
 * it would match ordinary words. Two small additions to that rule:
 * <ul>
 * <li>A name that starts with a dot (".NET") is looked for with the dot, because without
 * it the word would be a plain "net": ".NET" matches ".NET 8" and "ASP.NET", not "net
 * salary".</li>
 * <li>{@link #ALIASES}: the few ways of writing a technology that the rule cannot see
 * ("NodeJS", "k8s"). An alias only links when its target already exists in the
 * table.</li>
 * </ul>
 * <p>
 * Each job is read in a short transaction of its own (a failure on one job is logged and
 * the next goes on), and nothing here calls the network.
 */
@Component
@RequiredArgsConstructor
public class DescriptionTechnologyLinker {

	private static final Logger log = LoggerFactory.getLogger(DescriptionTechnologyLinker.class);

	/** A description longer than this is cut before being read. */
	static final int MAX_TEXT_CHARS = 60_000;

	/**
	 * The other ways of writing a technology, in one place: what the text says -> the
	 * technology it links (by name, as it is in the table). Keep it short; "Go" is here
	 * only as "golang" because "go" alone is an ordinary word.
	 */
	static final Map<String, String> ALIASES = Map.of("nodejs", "Node.js", "node", "Node.js", "reactjs", "React",
			"postgres", "PostgreSQL", "k8s", "Kubernetes", "golang", "Go", "dotnet", ".NET", "dot net", ".NET");

	private static final List<Alias> ALIAS_LIST = ALIASES.entrySet()
		.stream()
		.map((entry) -> new Alias(NameMatcher.words(entry.getKey()), entry.getKey(), entry.getValue()))
		.toList();

	private final JobRepository jobRepository;

	private final TechnologyRepository technologyRepository;

	private final JobTechnologyRepository jobTechnologyRepository;

	private final JobEnrichmentRepository enrichmentRepository;

	private final TransactionTemplate transactions;

	private final Clock clock;

	/**
	 * Reads the description of one job, if the rules above allow, and links what it
	 * finds. Never throws: a failure is logged.
	 * @param force read even if the job already has the TEXT mark (see the class comment)
	 * @return true if at least one technology was linked
	 */
	public boolean linkJob(Long jobId, boolean force) {
		return read(jobId, force, new LazyNames(this.technologyRepository)) > 0;
	}

	/**
	 * Pass over the jobs already in the database: active, with a description, with no
	 * technology and no TEXT mark, newest first, in blocks of {@code blockSize} and at
	 * most {@code maxBlocks} blocks (what is left waits for the next run). Every job read
	 * gets the mark, even with nothing found, so a job is never taken twice and the pass
	 * ends. The technology names are loaded once per block.
	 * @return how many jobs got at least one technology
	 */
	public int linkPending(int blockSize, int maxBlocks) {
		int linkedJobs = 0;
		Long before = Long.MAX_VALUE;
		for (int block = 0; block < maxBlocks; block++) {
			List<Long> ids = this.jobRepository.findIdsWithoutTechnologies(EnrichmentMethod.TEXT, before,
					PageRequest.of(0, blockSize));
			if (ids.isEmpty()) {
				break;
			}
			LazyNames names = new LazyNames(this.technologyRepository);
			for (Long id : ids) {
				if (read(id, false, names) > 0) {
					linkedJobs++;
				}
			}
			// Newest first: the last id is the lowest, the next block goes below it
			before = ids.get(ids.size() - 1);
			if (ids.size() < blockSize) {
				break;
			}
		}
		return linkedJobs;
	}

	private int read(Long jobId, boolean force, LazyNames names) {
		try {
			Integer found = this.transactions.execute((status) -> readInTransaction(jobId, force, names));
			return (found == null) ? 0 : found;
		}
		catch (RuntimeException ex) {
			log.warn("Could not read the technologies in the description of job {}: {}", jobId, ex.toString());
			return 0;
		}
	}

	private int readInTransaction(Long jobId, boolean force, LazyNames names) {
		Job job = this.jobRepository.findById(jobId).orElse(null);
		if (job == null || job.getDescription() == null || job.getDescription().isBlank()) {
			return 0;
		}
		if (!force && this.enrichmentRepository.existsByJobIdAndMethod(jobId, EnrichmentMethod.TEXT)) {
			return 0;
		}
		if (!this.jobTechnologyRepository.findByJobId(jobId).isEmpty()) {
			return 0;
		}
		String text = PromptText.htmlToText(job.getDescription(), MAX_TEXT_CHARS);
		// The job has no job_technology row (checked above, in this transaction), so the
		// ids are new and a plain save is enough
		Set<Long> found = text.isBlank() ? Set.of() : names.get().find(text);
		for (Long technologyId : found) {
			this.jobTechnologyRepository.save(new JobTechnology(jobId, technologyId));
		}
		this.enrichmentRepository
			.save(new JobEnrichment(jobId, EnrichmentMethod.TEXT, found.size(), LocalDateTime.now(this.clock)));
		return found.size();
	}

	private record Alias(List<String> words, String phrase, String target) {
	}

	/** One technology of the table, prepared for the search in a text. */
	private record Entry(Long id, String name, List<String> words, String literal) {
	}

	/**
	 * The technology table, loaded the first time a job needs it (a job that is not read
	 * never costs the query) and reused by the jobs of the same block.
	 */
	private static final class LazyNames {

		private final TechnologyRepository repository;

		private Names names;

		LazyNames(TechnologyRepository repository) {
			this.repository = repository;
		}

		Names get() {
			if (this.names == null) {
				this.names = new Names(this.repository.findAll());
			}
			return this.names;
		}

	}

	/** The names of the technologies and the search of them in a text. */
	private static final class Names {

		private final List<Entry> entries = new ArrayList<>();

		private final Map<String, Long> idByName = new HashMap<>();

		Names(List<Technology> technologies) {
			for (Technology technology : technologies) {
				String name = technology.getName();
				this.idByName.putIfAbsent(NameMatcher.normalize(name), technology.getId());
				// With a leading dot (".NET") the words would lose the dot: looked up as
				// it is
				String literal = name.strip().startsWith(".") ? NameMatcher.normalize(name) : null;
				List<String> words = NameMatcher.words(name);
				if (literal != null || !words.isEmpty()) {
					this.entries.add(new Entry(technology.getId(), name, words, literal));
				}
			}
		}

		/** Ids of the technologies the text mentions (and of the aliases it uses). */
		Set<Long> find(String text) {
			Set<String> textWords = new HashSet<>(NameMatcher.words(text));
			String normalized = NameMatcher.normalize(text);
			Set<Long> found = new LinkedHashSet<>();
			for (Entry entry : this.entries) {
				if (entry.literal() != null) {
					if (containsLiteral(normalized, entry.literal())) {
						found.add(entry.id());
					}
				}
				// The cheap test first: every word of the name must be in the text; the
				// exact rule (order, together, short names) is NameMatcher's
				else if (textWords.containsAll(entry.words()) && NameMatcher.mentions(text, entry.name())) {
					found.add(entry.id());
				}
			}
			for (Alias alias : ALIAS_LIST) {
				Long target = this.idByName.get(NameMatcher.normalize(alias.target()));
				if (target != null && !found.contains(target) && textWords.containsAll(alias.words())
						&& NameMatcher.mentions(text, alias.phrase())) {
					found.add(target);
				}
			}
			return found;
		}

		/** The literal, not followed by a letter or digit (".net" yes, ".netty" no). */
		private static boolean containsLiteral(String text, String literal) {
			int from = text.indexOf(literal);
			while (from >= 0) {
				int end = from + literal.length();
				if (end >= text.length() || !Character.isLetterOrDigit(text.charAt(end))) {
					return true;
				}
				from = text.indexOf(literal, from + 1);
			}
			return false;
		}

	}

}
