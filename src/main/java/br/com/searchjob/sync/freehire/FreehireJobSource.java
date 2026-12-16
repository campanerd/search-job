package br.com.searchjob.sync.freehire;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.JobSourceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Reads the most recent jobs of freehire for the configured countries (Portugal and
 * Brazil by default): one search for all the countries together, newest first, page by
 * page until the pages end or the ceiling of pages is reached. It keeps a minimum
 * interval between requests (the API allows only 2 per second when {@code offset} is
 * used) and retries a 429 (using Retry-After when it comes; without it, the backoff,
 * because the 429 may come from the proxy with a body that is not JSON).
 * <p>
 * The search always asks {@code countries_only=true}, which leaves out the remote jobs
 * that are open to dozens of countries, and {@code sort=posted_at&order=desc} (without it
 * the order is by relevance and "the newest page" would mean nothing). The filter is
 * translated like this (several values of one field are a list separated by commas,
 * "or"):
 * <ul>
 * <li>levels to {@code seniority}: INTERN {@code intern}, JUNIOR {@code junior}, MID
 * {@code middle}, SENIOR {@code senior}, TECH_LEAD {@code lead}, STAFF {@code staff}.
 * There is no exact value for two of ours: <b>SPECIALIST is sent as {@code principal}</b>
 * (the highest individual level of the API) and <b>COORDINATOR is sent as
 * {@code lead}</b> (it is read as TECH_LEAD);</li>
 * <li>areas to {@code category}: BACKEND, FRONTEND, FULLSTACK, MOBILE, DEVOPS, QA and
 * SECURITY have the same name, DATA is {@code data_engineering}. AI, CX and PRODUCT are
 * not known categories of the API, so they are not sent (the search is wider and the
 * score of each profile separates the jobs later). Jobs of the generic category
 * {@code software_engineering} are not found when a category is asked;</li>
 * <li>work modes to {@code work_mode} ({@code remote}, {@code hybrid}, {@code onsite});
 * contract types to {@code engagement} ({@code clt}, {@code pj});</li>
 * <li>the search term to {@code q}.</li>
 * </ul>
 * {@code seniority_include_unspecified} is not sent: jobs with no level are not found
 * when a level is asked (decision to revisit later). Only jobs of the last
 * {@code maxAgeDays} days are asked ({@code posted_within_days}).
 * <p>
 * The technologies of a job ({@code skills}) are linked only if they already exist in the
 * technology table: the source receives the names of the table (a supplier read once per
 * search), keeps the skills that match one of them (ignoring case, accents, hyphens,
 * spaces and slashes) and returns those names; it never makes up a technology from a
 * slug. If the names cannot be read, the jobs come without technologies (the description
 * is read later by the sync).
 * <p>
 * This source does not check one job (no detail, no "is it still open" check yet: that
 * comes later, from {@code GET /jobs/{slug}} and {@code closed_at}). <b>The description
 * may come cut in the list</b> (to be confirmed with one call per job). The same job can
 * also come from another source (Meu Padrinho, API BR, ITJobs.pt); the duplicates between
 * sources are not handled here. Without a paid plan the use of freehire is personal and
 * not commercial.
 * <p>
 * If a request fails after some page was already read, what was read is returned (with a
 * warning in the log and in the result) instead of throwing everything away; if nothing
 * was read, it throws.
 */
public class FreehireJobSource implements JobSource {

	private static final Logger log = LoggerFactory.getLogger(FreehireJobSource.class);

	private static final String USER_AGENT = "search-job/0.1 (study project)";

	/** The API does not accept {@code offset + limit} above this. */
	static final int MAX_WINDOW = 10_000;

	private final FreehireProperties properties;

	private final FreehireJobMapper mapper;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	private final Sleeper sleeper;

	private final Supplier<? extends Collection<String>> technologyNames;

	private final HttpClient httpClient;

	// State of the wait between requests; always read and written inside synchronized
	// methods
	private long lastRequestNanos;

	private boolean requestedBefore;

	private long notBeforeNanos;

	private boolean blocked;

	public FreehireJobSource(FreehireProperties properties, Clock clock, JsonMapper jsonMapper,
			Supplier<? extends Collection<String>> technologyNames) {
		this(properties, clock, jsonMapper, technologyNames, Thread::sleep);
	}

	FreehireJobSource(FreehireProperties properties, Clock clock, JsonMapper jsonMapper,
			Supplier<? extends Collection<String>> technologyNames, Sleeper sleeper) {
		this.properties = properties;
		this.clock = clock;
		this.jsonMapper = jsonMapper;
		this.technologyNames = technologyNames;
		this.sleeper = sleeper;
		this.mapper = new FreehireJobMapper(clock);
		this.httpClient = HttpClient.newBuilder().connectTimeout(properties.requestTimeout()).build();
	}

	@Override
	public Source source() {
		return Source.FREEHIRE;
	}

	@Override
	public boolean enabled() {
		return this.properties.enabled();
	}

	@Override
	public String disabledHint() {
		return "set SYNC_FREEHIRE_ENABLED=true (sync.freehire.enabled) to sync it; for now it is personal, non-commercial use";
	}

	@Override
	public int pageSize() {
		return this.properties.pageSize();
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		if (!this.properties.enabled()) {
			throw new JobSourceDisabledException("Freehire source is disabled");
		}
		Map<String, Job> jobs = new LinkedHashMap<>();
		Map<String, List<String>> skillsByJob = new LinkedHashMap<>();
		List<String> warnings = new ArrayList<>();
		Read read = new Read();
		try {
			readPages(filter, jobs, skillsByJob, read);
		}
		catch (JobSourceException ex) {
			if (read.pagesRead == 0 || Thread.currentThread().isInterrupted()) {
				throw ex;
			}
			log.warn("Freehire search stopped early: {}", ex.getMessage());
			// What was read is kept, but the sync has to be told that the rest is missing
			warnings.add("Freehire search stopped early, so some jobs may be missing");
			read.truncated = true;
		}
		int total = (read.reportedTotal != null) ? read.reportedTotal : read.itemsRead;
		return new JobSearchResult(new ArrayList<>(jobs.values()), total, technologiesOf(skillsByJob), read.truncated,
				warnings);
	}

	/**
	 * Levels become the ones freehire has (COORDINATOR is the same as TECH_LEAD), areas
	 * without a category are dropped, and every set is written in the order of its enum,
	 * so two filters that give the same request are equal. Nothing else is cleared: the
	 * source reads the term, the work modes and the contract types too.
	 */
	@Override
	public JobFilter normalize(JobFilter filter) {
		Set<Level> levels = new LinkedHashSet<>();
		for (Level level : Level.values()) {
			if (filter.levels().contains(level)) {
				levels.add(level == Level.COORDINATOR ? Level.TECH_LEAD : level);
			}
		}
		Set<Area> areas = new LinkedHashSet<>();
		for (Area area : Area.values()) {
			if (filter.areas().contains(area) && category(area) != null) {
				areas.add(area);
			}
		}
		Set<WorkMode> workModes = new LinkedHashSet<>();
		for (WorkMode workMode : WorkMode.values()) {
			if (filter.workModes().contains(workMode)) {
				workModes.add(workMode);
			}
		}
		Set<ContractType> contractTypes = new LinkedHashSet<>();
		for (ContractType contractType : ContractType.values()) {
			if (filter.contractTypes().contains(contractType)) {
				contractTypes.add(contractType);
			}
		}
		return new JobFilter(levels, areas, workModes, contractTypes, filter.searchTerm());
	}

	/** What one call gathered, besides the jobs. */
	private static final class Read {

		/** Total the API reports for the search, or null if it did not say. */
		Integer reportedTotal;

		int itemsRead;

		int pagesRead;

		/** True when the search stopped at a ceiling with more jobs left. */
		boolean truncated;

	}

	private void readPages(JobFilter filter, Map<String, Job> jobs, Map<String, List<String>> skillsByJob, Read read) {
		int offset = 0;
		for (int i = 0; i < this.properties.maxPages(); i++) {
			if (offset + this.properties.pageSize() > MAX_WINDOW) {
				// The API refuses to go further; there may be more jobs
				read.truncated = true;
				return;
			}
			JsonNode root = readPage(buildUri(filter, offset));
			read.pagesRead++;
			JsonNode items = itemsOf(root);
			if (items == null || items.isEmpty()) {
				return;
			}
			Integer total = totalOf(root);
			if (total != null) {
				read.reportedTotal = total;
			}
			read.itemsRead += items.size();
			for (JsonNode item : items) {
				Job job = this.mapper.toJob(item);
				if (job == null) {
					// A job without slug or title cannot be stored
					log.warn("Skipping a Freehire item without public_slug or title");
					continue;
				}
				if (jobs.putIfAbsent(job.getExternalId(), job) == null) {
					List<String> skills = FreehireJobMapper.skills(item);
					if (!skills.isEmpty()) {
						skillsByJob.put(job.getExternalId(), skills);
					}
				}
			}
			// The API may give fewer per page than asked: its own limit is the one that
			// counts
			int limit = limitOf(root, this.properties.pageSize());
			offset += items.size();
			boolean lastPage = items.size() < limit;
			boolean allRead = total != null && offset >= total;
			if (lastPage || allRead) {
				return;
			}
		}
		// Ran out of pages the settings allow while the API still had more
		read.truncated = true;
	}

	/**
	 * Names of the technologies of the table that the skills of each job point to. Empty
	 * when no job has skills (the table is not even read).
	 */
	private Map<String, List<String>> technologiesOf(Map<String, List<String>> skillsByJob) {
		if (skillsByJob.isEmpty()) {
			return Map.of();
		}
		Map<String, String> index;
		try {
			index = FreehireJobMapper.technologyIndex(this.technologyNames.get());
		}
		catch (RuntimeException ex) {
			log.warn("Could not read the technology names; Freehire jobs come without technologies: {}", ex.toString());
			return Map.of();
		}
		Map<String, List<String>> result = new LinkedHashMap<>();
		skillsByJob.forEach((externalId, skills) -> {
			List<String> known = FreehireJobMapper.knownTechnologies(skills, index);
			if (!known.isEmpty()) {
				result.put(externalId, known);
			}
		});
		return result;
	}

	/**
	 * Builds the address of one page. Not confirmed against the real API yet; check the
	 * names of the parameters in the first manual run.
	 */
	URI buildUri(JobFilter filter, int offset) {
		List<String> params = new ArrayList<>();
		params.add("countries=" + joinEncoded(countries()));
		params.add("countries_only=true");
		params.add("sort=posted_at");
		params.add("order=desc");
		params.add("limit=" + this.properties.pageSize());
		params.add("offset=" + offset);
		if (this.properties.maxAgeDays() > 0) {
			params.add("posted_within_days=" + this.properties.maxAgeDays());
		}
		addList(params, "seniority", seniorities(filter));
		addList(params, "category", categories(filter));
		addList(params, "work_mode", workModes(filter));
		addList(params, "engagement", engagements(filter));
		if (filter.searchTerm() != null) {
			params.add("q=" + encode(filter.searchTerm()));
		}
		String base = this.properties.baseUrl().replaceAll("/+$", "");
		return URI.create(base + "/jobs/search?" + String.join("&", params));
	}

	private static void addList(List<String> params, String name, Collection<String> values) {
		if (!values.isEmpty()) {
			params.add(name + "=" + joinEncoded(values));
		}
	}

	private static List<String> seniorities(JobFilter filter) {
		Set<String> values = new LinkedHashSet<>();
		for (Level level : Level.values()) {
			if (filter.levels().contains(level)) {
				values.add(switch (level) {
					case INTERN -> "intern";
					case JUNIOR -> "junior";
					case MID -> "middle";
					case SENIOR -> "senior";
					case SPECIALIST -> "principal";
					case TECH_LEAD, COORDINATOR -> "lead";
					case STAFF -> "staff";
				});
			}
		}
		return List.copyOf(values);
	}

	/** The category of the API for an area; null when it is not a category we know. */
	private static String category(Area area) {
		return switch (area) {
			case BACKEND -> "backend";
			case FRONTEND -> "frontend";
			case FULLSTACK -> "fullstack";
			case MOBILE -> "mobile";
			case DEVOPS -> "devops";
			case QA -> "qa";
			case SECURITY -> "security";
			case DATA -> "data_engineering";
			case AI, CX, PRODUCT -> null;
		};
	}

	private static List<String> categories(JobFilter filter) {
		List<String> values = new ArrayList<>();
		for (Area area : Area.values()) {
			String category = category(area);
			if (filter.areas().contains(area) && category != null) {
				values.add(category);
			}
		}
		return values;
	}

	private static List<String> workModes(JobFilter filter) {
		List<String> values = new ArrayList<>();
		for (WorkMode workMode : WorkMode.values()) {
			if (filter.workModes().contains(workMode)) {
				values.add(switch (workMode) {
					case REMOTE -> "remote";
					case HYBRID -> "hybrid";
					case ONSITE -> "onsite";
				});
			}
		}
		return values;
	}

	private static List<String> engagements(JobFilter filter) {
		List<String> values = new ArrayList<>();
		for (ContractType contractType : ContractType.values()) {
			if (filter.contractTypes().contains(contractType)) {
				values.add(contractType.name().toLowerCase(Locale.ROOT));
			}
		}
		return values;
	}

	private List<String> countries() {
		return this.properties.countries()
			.stream()
			.filter((country) -> country != null && !country.isBlank())
			.map(String::trim)
			.distinct()
			.toList();
	}

	private static String joinEncoded(Collection<String> values) {
		return values.stream().map(FreehireJobSource::encode).collect(Collectors.joining(","));
	}

	private static String encode(String value) {
		// URLEncoder writes a space as "+"; in a query "%20" is the safer way
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

	/**
	 * The list of jobs: {@code data} of the envelope, or the answer itself if it is a
	 * list.
	 */
	private static JsonNode itemsOf(JsonNode root) {
		if (root == null) {
			return null;
		}
		if (root.isArray()) {
			return root;
		}
		JsonNode items = root.get("data");
		return (items != null && items.isArray()) ? items : null;
	}

	private static Integer totalOf(JsonNode root) {
		JsonNode total = metaNumber(root, "total");
		return (total != null && total.longValue() >= 0) ? (int) Math.min(total.longValue(), Integer.MAX_VALUE) : null;
	}

	/** The {@code meta.limit} the API says it used, if it is a positive number. */
	private static int limitOf(JsonNode root, int asked) {
		JsonNode limit = metaNumber(root, "limit");
		return (limit != null && limit.longValue() > 0) ? (int) Math.min(limit.longValue(), Integer.MAX_VALUE) : asked;
	}

	private static JsonNode metaNumber(JsonNode root, String field) {
		if (root == null || !root.isObject()) {
			return null;
		}
		JsonNode meta = root.get("meta");
		if (meta == null || !meta.isObject()) {
			return null;
		}
		JsonNode value = meta.get(field);
		return (value != null && value.isNumber()) ? value : null;
	}

	/** One request with the 429 rules; returns the tree of the answer (null for 204). */
	private JsonNode readPage(URI uri) {
		int retries = 0;
		while (true) {
			HttpResponse<String> response = send(uri);
			int status = response.statusCode();
			if (status == 204) {
				return null;
			}
			if (status >= 200 && status < 300) {
				return parse(response.body());
			}
			if (status == 429) {
				// The body of a 429 is never read: it may not be JSON
				Duration delay = retryDelay(response);
				if (delay.compareTo(this.properties.maxRetryWait()) > 0) {
					// Too long to wait here; the caller tries again in its next round
					throw new JobSourceException("Freehire rate limited, retry after " + delay.toSeconds() + " s");
				}
				// Also holds back the next calls, not only this one
				blockFor(delay);
				if (retries < this.properties.maxRetries()) {
					retries++;
					continue;
				}
			}
			throw new JobSourceException("Freehire answered with status " + status
					+ (status == 429 ? " after " + retries + " retries" : ""));
		}
	}

	private JsonNode parse(String body) {
		if (body == null || body.isBlank()) {
			return null;
		}
		try {
			return this.jsonMapper.readTree(body);
		}
		catch (JacksonException ex) {
			throw new JobSourceException("Freehire answered with an unreadable list", ex);
		}
	}

	private HttpResponse<String> send(URI uri) {
		waitForTurn();
		HttpRequest request = HttpRequest.newBuilder(uri)
			.GET()
			.timeout(this.properties.requestTimeout())
			.header("Accept", "application/json")
			.header("User-Agent", USER_AGENT)
			.build();
		try {
			return this.httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}
		catch (IOException ex) {
			throw new JobSourceException("Could not reach Freehire: " + ex.getClass().getSimpleName(), ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new JobSourceException("Interrupted while waiting for Freehire", ex);
		}
	}

	/**
	 * Guarantees the minimum interval between the start of two requests and respects a
	 * "not before" set by a 429.
	 */
	private synchronized void waitForTurn() {
		long now = System.nanoTime();
		Duration remaining = Duration.ZERO;
		if (this.requestedBefore) {
			remaining = this.properties.minInterval().minusNanos(now - this.lastRequestNanos);
		}
		if (this.blocked) {
			Duration untilFree = Duration.ofNanos(this.notBeforeNanos - now);
			if (untilFree.compareTo(remaining) > 0) {
				remaining = untilFree;
			}
		}
		pause(remaining);
		this.requestedBefore = true;
		this.lastRequestNanos = System.nanoTime();
	}

	/** No request may start during the given time (counted from now). */
	private synchronized void blockFor(Duration duration) {
		if (duration.isZero() || duration.isNegative()) {
			return;
		}
		long candidate = System.nanoTime() + duration.toNanos();
		if (!this.blocked || candidate - this.notBeforeNanos > 0) {
			this.notBeforeNanos = candidate;
			this.blocked = true;
		}
	}

	private void pause(Duration duration) {
		if (duration.isZero() || duration.isNegative()) {
			return;
		}
		try {
			this.sleeper.sleep(duration);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new JobSourceException("Interrupted while waiting for Freehire", ex);
		}
	}

	/**
	 * Retry-After in seconds or as an HTTP date; without it (or unreadable), the backoff.
	 * A negative value or a date in the past means no wait.
	 */
	private Duration retryDelay(HttpResponse<String> response) {
		String header = response.headers().firstValue("Retry-After").map(String::trim).orElse(null);
		if (header == null || header.isEmpty()) {
			return this.properties.retryBackoff();
		}
		try {
			long seconds = Long.parseLong(header);
			return (seconds <= 0) ? Duration.ZERO : Duration.ofSeconds(seconds);
		}
		catch (NumberFormatException ex) {
			// not seconds, try an HTTP date
		}
		try {
			ZonedDateTime date = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME);
			Duration wait = Duration.between(this.clock.instant(), date.toInstant());
			return wait.isNegative() ? Duration.ZERO : wait;
		}
		catch (DateTimeParseException ex) {
			return this.properties.retryBackoff();
		}
	}

	/** Pauses the current thread; replaced in tests to avoid real waits. */
	@FunctionalInterface
	interface Sleeper {

		void sleep(Duration duration) throws InterruptedException;

	}

}
