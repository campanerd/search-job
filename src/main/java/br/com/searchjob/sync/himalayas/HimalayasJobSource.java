package br.com.searchjob.sync.himalayas;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the most recent remote jobs of Himalayas for each configured country (one search
 * per country, newest first, page by page until the pages end or the ceiling of pages is
 * reached). It keeps a minimum interval between requests and retries a 429 (using
 * Retry-After when it comes).
 * <p>
 * Himalayas only lists remote jobs and the search is broad on purpose (the score of each
 * profile separates the jobs later), so of the filter only the search term is sent; the
 * levels, areas and contract types are ignored. A filter that asks only for work modes
 * other than remote gets an empty answer without any request. Jobs that appear in more
 * than one country are returned once.
 * <p>
 * If a request fails after some page was already read, what was read is returned (with a
 * warning in the log) instead of throwing everything away; if nothing was read, it
 * throws.
 */
public class HimalayasJobSource implements JobSource, AutoCloseable {

	private static final Logger log = LoggerFactory.getLogger(HimalayasJobSource.class);

	private static final String USER_AGENT = "search-job/0.1 (study project)";

	private final HimalayasProperties properties;

	private final HimalayasJobMapper mapper;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	private final Sleeper sleeper;

	private final HttpClient httpClient;

	// State of the wait between requests; always read and written inside synchronized
	// methods
	private long lastRequestNanos;

	private boolean requestedBefore;

	private long notBeforeNanos;

	private boolean blocked;

	public HimalayasJobSource(HimalayasProperties properties, Clock clock, JsonMapper jsonMapper) {
		this(properties, clock, jsonMapper, Thread::sleep);
	}

	HimalayasJobSource(HimalayasProperties properties, Clock clock, JsonMapper jsonMapper, Sleeper sleeper) {
		this.properties = properties;
		this.clock = clock;
		this.jsonMapper = jsonMapper;
		this.sleeper = sleeper;
		this.mapper = new HimalayasJobMapper(clock);
		this.httpClient = HttpClient.newBuilder().connectTimeout(properties.requestTimeout()).build();
	}

	/**
	 * Releases the HTTP client; Spring calls it when the application stops. An open
	 * client holds a thread until it is garbage collected (on Windows, JDK 26 allows
	 * about 256 of them), and past the limit a request never returns, not even by
	 * timeout.
	 */
	@Override
	public void close() {
		this.httpClient.shutdownNow();
	}

	@Override
	public Source source() {
		return Source.HIMALAYAS;
	}

	@Override
	public boolean enabled() {
		return this.properties.enabled();
	}

	@Override
	public int pageSize() {
		return this.properties.pageSize();
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		if (!this.properties.enabled()) {
			throw new JobSourceDisabledException("Himalayas source is disabled");
		}
		if (!filter.workModes().isEmpty() && !filter.workModes().contains(WorkMode.REMOTE)) {
			// Every job there is remote
			return JobSearchResult.empty();
		}
		String query = (filter.searchTerm() != null) ? filter.searchTerm() : this.properties.query();
		Collected collected = new Collected();
		List<String> warnings = new ArrayList<>();
		for (String country : countries()) {
			try {
				readCountry(country, query, collected);
			}
			catch (JobSourceException ex) {
				if (collected.pagesRead == 0 || Thread.currentThread().isInterrupted()) {
					throw ex;
				}
				log.warn("Himalayas search stopped early for country {}: {}", country, ex.getMessage());
				// What was read is kept, but the sync has to be told that the rest is
				// missing
				warnings.add("Himalayas search stopped early at country " + country + ", so some jobs may be missing");
				collected.truncated = true;
				break;
			}
		}
		return new JobSearchResult(new ArrayList<>(collected.jobs.values()), collected.total, Map.of(),
				collected.truncated, warnings);
	}

	/**
	 * Himalayas lists only remote jobs, does not use level, area or contract type, and
	 * searches the default query when there is no term. A filter that asks only for work
	 * modes other than remote gets an empty answer, so the exact modes do not matter
	 * otherwise: they are cleared when remote is accepted.
	 */
	@Override
	public JobFilter normalize(JobFilter filter) {
		String term = (filter.searchTerm() != null) ? filter.searchTerm() : this.properties.query();
		boolean acceptsRemote = filter.workModes().isEmpty() || filter.workModes().contains(WorkMode.REMOTE);
		return new JobFilter(null, null, acceptsRemote ? null : filter.workModes(), null, term);
	}

	private List<String> countries() {
		return this.properties.countries()
			.stream()
			.filter((country) -> country != null && !country.isBlank())
			.map(String::trim)
			.distinct()
			.toList();
	}

	/** What the searches of one call gathered. */
	private static final class Collected {

		final Map<String, Job> jobs = new LinkedHashMap<>();

		/**
		 * Total the source reports (or items read, when it does not), over all countries.
		 */
		int total;

		int pagesRead;

		/** True when a country stopped at the ceiling of pages with more jobs left. */
		boolean truncated;

	}

	/**
	 * Reads the pages of one country. The total of the country is the {@code totalCount}
	 * the API reports; without it, the number of items read (before discarding invalid
	 * ones).
	 */
	private void readCountry(String country, String query, Collected collected) {
		Integer reportedTotal = null;
		int itemsRead = 0;
		boolean ended = false;
		try {
			for (int i = 0; i < this.properties.maxPages(); i++) {
				int page = this.properties.firstPage() + i;
				JsonNode root = readPage(buildUri(country, query, page));
				collected.pagesRead++;
				JsonNode items = itemsOf(root);
				if (items == null || items.isEmpty()) {
					ended = true;
					break;
				}
				Integer total = totalOf(root);
				if (total != null) {
					reportedTotal = total;
				}
				itemsRead += items.size();
				for (JsonNode item : items) {
					Job job = this.mapper.toJob(item);
					if (job == null) {
						// A job without id or title cannot be stored
						log.warn("Skipping a Himalayas item without guid or title");
						continue;
					}
					collected.jobs.putIfAbsent(job.getExternalId(), job);
				}
				boolean lastPage = items.size() < this.properties.pageSize();
				boolean allRead = reportedTotal != null && itemsRead >= reportedTotal;
				if (lastPage || allRead) {
					ended = true;
					break;
				}
			}
			// Ran out of pages the settings allow while the API still had more
			if (!ended) {
				collected.truncated = true;
			}
		}
		finally {
			collected.total += (reportedTotal != null) ? reportedTotal : itemsRead;
		}
	}

	/**
	 * Builds the address of one page. Not confirmed against the real API yet: that the
	 * first page is {@code 1}, that {@code country} takes the two-letter code, and that
	 * {@code q} is a text search. Check this in the first manual run.
	 */
	URI buildUri(String country, String query, int page) {
		List<String> params = new ArrayList<>();
		params.add("q=" + encode(query));
		params.add("country=" + encode(country));
		if (this.properties.excludeWorldwide()) {
			params.add("exclude_worldwide=true");
		}
		params.add("sort=recent");
		params.add("page=" + page);
		String base = this.properties.baseUrl().replaceAll("/+$", "");
		return URI.create(base + "/search?" + String.join("&", params));
	}

	private static String encode(String value) {
		// URLEncoder writes a space as "+"; in a query "%20" is the safer way
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

	/**
	 * The list of jobs: {@code jobs} of the envelope, or the answer itself if it is a
	 * list.
	 */
	private static JsonNode itemsOf(JsonNode root) {
		if (root == null) {
			return null;
		}
		if (root.isArray()) {
			return root;
		}
		JsonNode items = root.get("jobs");
		return (items != null && items.isArray()) ? items : null;
	}

	private static Integer totalOf(JsonNode root) {
		if (root == null || !root.isObject()) {
			return null;
		}
		JsonNode total = root.get("totalCount");
		return (total != null && total.isNumber() && total.longValue() >= 0)
				? (int) Math.min(total.longValue(), Integer.MAX_VALUE) : null;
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
				Duration delay = retryDelay(response);
				if (delay.compareTo(this.properties.maxRetryWait()) > 0) {
					// Too long to wait here; the caller tries again in its next round
					throw new JobSourceException("Himalayas rate limited, retry after " + delay.toSeconds() + " s");
				}
				// Also holds back the next calls, not only this one
				blockFor(delay);
				if (retries < this.properties.maxRetries()) {
					retries++;
					continue;
				}
			}
			throw new JobSourceException("Himalayas answered with status " + status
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
			throw new JobSourceException("Himalayas answered with an unreadable list", ex);
		}
	}

	private HttpResponse<String> send(URI uri) {
		waitForTurn();
		HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
			.GET()
			.timeout(this.properties.requestTimeout())
			.header("Accept", "application/json")
			.header("User-Agent", USER_AGENT);
		String apiKey = this.properties.apiKey();
		if (apiKey != null && !apiKey.isBlank()) {
			// Not confirmed against the real API: the way the free key is sent
			builder.header("Authorization", "Bearer " + apiKey.trim());
		}
		try {
			return this.httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}
		catch (IOException ex) {
			throw new JobSourceException("Could not reach Himalayas: " + ex.getClass().getSimpleName(), ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new JobSourceException("Interrupted while waiting for Himalayas", ex);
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
			throw new JobSourceException("Interrupted while waiting for Himalayas", ex);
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
