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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Links to a job the technologies its description (or its title, when there is no
 * description) mentions (enrichment method TEXT, no AI). Most sources do not bring
 * technologies, so without this the search by profile has nothing to compare and a
 * REQUIRED technology cuts nothing.
 * <p>
 * Rules:
 * <ul>
 * <li>Only technologies that already exist in the {@code technology} table are linked;
 * this class never creates one (a text has too many capitalized words that are not
 * technologies).</li>
 * <li>A job is read only if it is <b>active</b>, has a description or a title and
 * <b>no</b> {@code job_technology} row: when the source brought technologies, they are
 * the truth and the text is not read. An inactive job is never read, neither by the hook
 * after a write (a sync that has just closed it) nor by the pass, so both behave the
 * same; if it opens again, the next sync reads it.</li>
 * <li>The reading is marked in {@code job_enrichment} (method TEXT), even when nothing
 * was found, and a marked job is not read again. The exception is {@code force}, used
 * when the detail of the job has just written a new description: it reads again and
 * replaces the mark (it still does nothing if the job already has technologies, except
 * for the title case below).</li>
 * <li>A job with a null or empty description is read by its <b>title</b> (plain text, not
 * HTML), with the same rules, and marked TEXT too (with 0 if nothing was found), so it is
 * not read again at every run. Some sources never bring a description (API BR) and the
 * title often names the technology ("FullStack Java na Montreal"). A title has less
 * context than a description, but the name rules are the same: "Go" and "R" are never
 * found and "Java" is not found in "JavaScript". When the description arrives later
 * ({@code force}), it is read even with the title mark; the technologies linked by the
 * title are kept and the ones the description adds are linked too (only if the job has no
 * AI mark, because then the technologies may come from the AI).</li>
 * <li>A description with only spaces or only tags is marked with 0 (for the queue it is a
 * description, and the queue cannot read HTML), so the job leaves the queue.</li>
 * </ul>
 * <p>
 * How a name is found in the text: see {@link NameMatcher#mentions}. The words of the
 * name must appear together and in order, ignoring case and accents, and a word is never
 * cut ("Java" is not in "JavaScript", "SQL" is not in "MySQL"). Consequences, all on
 * purpose: "Spring Boot" in the text links both "Spring" and "Spring Boot", "React
 * Native" links "React" and "React Native" (but "React" alone does not link "React
 * Native"), and a name of one or two letters ("Go", "R") is never found in a text because
 * it would match ordinary words. Three small additions to that rule:
 * <ul>
 * <li>A name that starts with a dot (".NET") is looked for with the dot, because without
 * it the word would be a plain "net": ".NET" matches ".NET 8" and "ASP.NET", not "net
 * salary".</li>
 * <li>Before any name is searched, every piece of the text without spaces that has "@",
 * "://" or "www." (an e-mail or a web address: "rh@java.com.br", "https://x.net",
 * "www.vagas.net") is replaced by a mark that is not a name (what is next to it, between
 * commas or parentheses, stays), so a name inside an address is not a mention and two
 * words around an address are not joined ("React https://x.com Native" is not "React
 * Native"). A domain written without "www." or a scheme ("empresa.net/carreiras") is not
 * recognized and can still link ".NET".</li>
 * <li>{@link #ALIASES}: the few ways of writing a technology that the rule cannot see
 * ("NodeJS", "k8s"). An alias only links when its target already exists in the table.
 * "node" alone is not an alias ("Kubernetes node" is not Node.js).</li>
 * </ul>
 * <p>
 * Each job is read in two short transactions (one checks the rules and takes the
 * description, one writes). The conversion of the HTML and the search of the names happen
 * between them, with no transaction open: the pool has one connection and a hostile text
 * must not hold it. A failure on one job is logged and the next goes on. Nothing here
 * calls the network.
 */
@Component
@RequiredArgsConstructor
public class DescriptionTechnologyLinker {

	private static final Logger log = LoggerFactory.getLogger(DescriptionTechnologyLinker.class);

	/**
	 * The text of a description longer than this is cut before the names are searched.
	 */
	static final int MAX_TEXT_CHARS = 60_000;

	/**
	 * The raw HTML is cut to this before it becomes text (a limit on the size, tags take
	 * characters).
	 */
	static final int MAX_HTML_CHARS = MAX_TEXT_CHARS * 4;

	/**
	 * The other ways of writing a technology, in one place: what the text says -> the
	 * technology it links (by name, as it is in the table). Keep it short; "Go" is here
	 * only as "golang" because "go" alone is an ordinary word.
	 */
	static final Map<String, String> ALIASES = Map.of("nodejs", "Node.js", "reactjs", "React", "postgres", "PostgreSQL",
			"k8s", "Kubernetes", "golang", "Go", "dotnet", ".NET", "dot net", ".NET");

	/**
	 * Put where an address was: a word (the words of a text come apart at anything that
	 * is not a letter or digit, so a sign would not separate the words around it) that is
	 * not the name of a technology.
	 */
	static final String ADDRESS_MARK = " xxaddressxx ";

	private static final Pattern ADDRESS_SEPARATORS = Pattern.compile("[,;()<>\\[\\]\"']");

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
	 * Pass over the jobs already in the database: active (with or without description;
	 * with none, the title is read), with no technology and no TEXT mark, newest first,
	 * in blocks of {@code blockSize} and at most {@code maxBlocks} blocks (what is left
	 * waits for the next run). Every job read gets the mark, even with nothing found, so
	 * a job is never taken twice and the pass ends. The technology names are loaded once
	 * per block.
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
			ToRead toRead = this.transactions.execute((status) -> textToRead(jobId, force));
			if (toRead == null) {
				return 0;
			}
			// No transaction is open from here to the write: the conversion and the
			// search
			// take a time that depends on a text we do not control
			String text = toRead.html()
					? PromptText.htmlToText(PromptText.cut(toRead.text(), MAX_HTML_CHARS), MAX_TEXT_CHARS)
					: PromptText.cut(toRead.text(), MAX_TEXT_CHARS);
			Set<Long> found = text.isBlank() ? Set.of() : names.get().find(text);
			Integer linked = this.transactions.execute((status) -> write(jobId, found, toRead.addToExisting()));
			return (linked == null) ? 0 : linked;
		}
		catch (RuntimeException ex) {
			log.warn("Could not read the technologies in the text of job {}: {}", jobId, ex.toString());
			return 0;
		}
	}

	/**
	 * The text to read (the description, or the title if there is no description), or
	 * null if the rules say the job must not be read now.
	 */
	private ToRead textToRead(Long jobId, boolean force) {
		Job job = this.jobRepository.findById(jobId).orElse(null);
		if (job == null || !job.isActive()) {
			return null;
		}
		boolean hasDescription = job.getDescription() != null && !job.getDescription().isEmpty();
		if (!hasDescription && (job.getTitle() == null || job.getTitle().isEmpty())) {
			return null;
		}
		boolean marked = this.enrichmentRepository.existsByJobIdAndMethod(jobId, EnrichmentMethod.TEXT);
		if (!force && marked) {
			return null;
		}
		boolean hasTechnologies = !this.jobTechnologyRepository.findByJobId(jobId).isEmpty();
		// The description came after a reading of the title: the links of that reading
		// stay and the description may add more. Without a TEXT mark the technologies
		// came from the source, and with an AI mark they may come from the AI: not read.
		boolean addToExisting = hasTechnologies && hasDescription && force && marked
				&& !this.enrichmentRepository.existsByJobIdAndMethod(jobId, EnrichmentMethod.AI);
		if (hasTechnologies && !addToExisting) {
			return null;
		}
		return hasDescription ? new ToRead(job.getDescription(), true, addToExisting)
				: new ToRead(job.getTitle(), false, false);
	}

	/**
	 * Writes the links and the mark. The job is checked again: it may have been deleted
	 * or have got technologies since the first transaction. With no job_technology row
	 * the ids are new, so a plain save is enough; with {@code addToExisting} only the ids
	 * that are not linked yet are saved. Returns how many links were written.
	 */
	private int write(Long jobId, Set<Long> found, boolean addToExisting) {
		if (!this.jobRepository.existsById(jobId)) {
			return 0;
		}
		Set<Long> already = new HashSet<>();
		for (JobTechnology link : this.jobTechnologyRepository.findByJobId(jobId)) {
			already.add(link.getTechnologyId());
		}
		if (!already.isEmpty() && !addToExisting) {
			return 0;
		}
		int written = 0;
		for (Long technologyId : found) {
			if (!already.contains(technologyId)) {
				this.jobTechnologyRepository.save(new JobTechnology(jobId, technologyId));
				written++;
			}
		}
		this.enrichmentRepository
			.save(new JobEnrichment(jobId, EnrichmentMethod.TEXT, found.size(), LocalDateTime.now(this.clock)));
		return written;
	}

	/** The text of a job to read and how: HTML (description) or plain (title). */
	private record ToRead(String text, boolean html, boolean addToExisting) {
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
		Set<Long> find(String fullText) {
			String text = withoutAddresses(fullText);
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

		/**
		 * Replaces every e-mail or web address by {@link #ADDRESS_MARK}. The text is cut
		 * at the spaces; in a piece that has an address, it is cut again at commas,
		 * semicolons, parentheses, brackets and quotes, and only the parts that are
		 * addresses are replaced ("Stack:Java,Docker;contato:rh@x.com" keeps Java and
		 * Docker). Linear in the length.
		 */
		private static String withoutAddresses(String text) {
			StringBuilder kept = new StringBuilder(text.length());
			for (String piece : text.split("\\s+")) {
				if (!isAddress(piece)) {
					kept.append(piece).append(' ');
					continue;
				}
				for (String part : ADDRESS_SEPARATORS.split(piece)) {
					kept.append(isAddress(part) ? ADDRESS_MARK : " " + part + " ");
				}
			}
			return kept.toString();
		}

		private static boolean isAddress(String piece) {
			String lower = piece.toLowerCase(Locale.ROOT);
			return lower.contains("@") || lower.contains("://") || lower.contains("www.");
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
