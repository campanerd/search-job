package br.com.searchjob.sync.apibr;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Reads the issues of the API BR (an aggregator of the job repositories of GitHub),
 * {@code GET <base>/issues?lang=pt&per_page=100&page=N}. The list does not bring the
 * description of the job. It reads the pages one after the other until the headers
 * {@code X-total-pages} say it is over (or {@code max-pages} is reached), keeps a minimum
 * interval between requests and retries a 429 (using Retry-After when it comes).
 * <p>
 * The API only filters by label and treats several labels as "or". So the filter sent to
 * it is only the technologies found in the search term (as {@code labels=Java,Python});
 * levels, areas, work modes and contract types are not sent, they are for our side to
 * apply on the saved jobs. The repositories to keep or drop come from the settings.
 * <p>
 * The labels of an issue become technologies by the dictionary of the translator or, when
 * they are not in it, by matching a name already in the technology table (given as a
 * supplier, read at each search): this source never creates a technology from an unknown
 * label. At the end of each search the labels nobody understood are logged with their
 * counts (info level, not a warning of the run).
 */
public class ApiBrJobSource implements JobSource, AutoCloseable {

	private static final Logger log = LoggerFactory.getLogger(ApiBrJobSource.class);

	/** How many labels without a translation go to the log of a search. */
	private static final int UNMAPPED_LOGGED = 20;

	private static final String USER_AGENT = "search-job/0.1 (study project)";

	private final ApiBrProperties properties;

	private final ApiBrJobMapper mapper;

	private final Supplier<? extends Collection<String>> technologyNames;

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

	public ApiBrJobSource(ApiBrProperties properties, Clock clock, JsonMapper jsonMapper,
			Supplier<? extends Collection<String>> technologyNames) {
		this(properties, clock, jsonMapper, Thread::sleep, technologyNames);
	}

	ApiBrJobSource(ApiBrProperties properties, Clock clock, JsonMapper jsonMapper, Sleeper sleeper) {
		this(properties, clock, jsonMapper, sleeper, List::of);
	}

	ApiBrJobSource(ApiBrProperties properties, Clock clock, JsonMapper jsonMapper, Sleeper sleeper,
			Supplier<? extends Collection<String>> technologyNames) {
		this.technologyNames = technologyNames;
		this.properties = properties;
		this.clock = clock;
		this.jsonMapper = jsonMapper;
		this.sleeper = sleeper;
		this.mapper = new ApiBrJobMapper(clock);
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
		return Source.API_BR;
	}

	@Override
	public boolean enabled() {
		return this.properties.enabled();
	}

	@Override
	public int pageSize() {
		return this.properties.perPage();
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		if (!this.properties.enabled()) {
			throw new JobSourceDisabledException("API BR source is disabled");
		}
		String labels = labelsOf(filter);
		boolean repositoryFilter = !this.properties.repositories().isEmpty()
				|| !this.properties.excludeRepositories().isEmpty();
		List<Job> jobs = new ArrayList<>();
		Map<String, List<String>> technologies = new LinkedHashMap<>();
		Set<String> seen = new HashSet<>();
		Map<String, String> technologyIndex = ApiBrLabelTranslator.technologyIndex(this.technologyNames.get());
		Map<String, Integer> unmapped = new HashMap<>();
		Integer headerTotal = null;
		int inScope = 0;
		boolean ended = false;
		for (int page = 1; page <= this.properties.maxPages(); page++) {
			HttpResponse<String> response = getPage(page, labels);
			if (response.statusCode() == 204) {
				ended = true;
				break;
			}
			JsonNode items = itemsOf(response.body());
			if (items == null) {
				ended = true;
				break;
			}
			if (page == 1) {
				headerTotal = number(response, "X-total-results");
			}
			for (JsonNode item : items) {
				String repository = repositoryOf(item);
				if (!isWanted(repository)) {
					continue;
				}
				inScope++;
				ApiBrJobMapper.Mapped mapped = this.mapper.toJob(item, repository, technologyIndex);
				if (mapped == null || !seen.add(mapped.job().getExternalId())) {
					continue;
				}
				jobs.add(mapped.job());
				mapped.unmapped().forEach((label) -> unmapped.merge(label, 1, Integer::sum));
				if (!mapped.technologies().isEmpty()) {
					technologies.put(mapped.job().getExternalId(), mapped.technologies());
				}
			}
			Integer totalPages = number(response, "X-total-pages");
			boolean last = (totalPages != null) ? page >= totalPages : items.size() < this.properties.perPage();
			if (last) {
				ended = true;
				break;
			}
		}
		logUnmapped(unmapped);
		// The header counts every issue of the API; with repositories dropped it would
		// say
		// more than we can ever get, so then the total is what was read
		int total = (!repositoryFilter && headerTotal != null) ? headerTotal : inScope;
		// Without "ended" the ceiling of pages was reached with more issues left
		return new JobSearchResult(jobs, total, technologies, !ended, List.of());
	}

	/**
	 * The labels with no translation, most frequent first (ties in alphabetical order),
	 * so we can see what the dictionary lacks. Only label names, which are text of the
	 * repositories; nothing about people.
	 */
	private static void logUnmapped(Map<String, Integer> unmapped) {
		if (unmapped.isEmpty()) {
			return;
		}
		String top = unmapped.entrySet()
			.stream()
			.sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
			.limit(UNMAPPED_LOGGED)
			.map((entry) -> cut(entry.getKey()) + "=" + entry.getValue())
			.collect(Collectors.joining(", "));
		log.info("API BR labels without a translation: {} different, most frequent: {}", unmapped.size(), top);
	}

	private static String cut(String label) {
		return (label.length() <= 60) ? label : label.substring(0, 60);
	}

	/**
	 * Only the technologies found in the search term reach the API (as {@code labels}),
	 * so the filter is reduced to them: levels, areas, work modes and contract types are
	 * cleared, and the term becomes the canonical names of the technologies, sorted and
	 * joined with commas. A term with no known technology becomes no term at all, which
	 * is the same request (every issue), so it is downloaded once and not once per term.
	 */
	@Override
	public JobFilter normalize(JobFilter filter) {
		Set<String> names = new TreeSet<>(technologiesOf(filter));
		return new JobFilter(null, null, null, null, names.isEmpty() ? null : String.join(",", names));
	}

	/**
	 * The technologies found in the search term, as the label names the API uses, joined
	 * with commas (which the API reads as "or"). Null when there is none: then the call
	 * has no {@code labels} and brings every issue.
	 */
	String labelsOf(JobFilter filter) {
		Set<String> names = technologiesOf(filter);
		if (names.isEmpty()) {
			return null;
		}
		return names.stream().map(ApiBrJobSource::encode).collect(Collectors.joining(","));
	}

	private static Set<String> technologiesOf(JobFilter filter) {
		Set<String> names = new LinkedHashSet<>();
		if (filter.searchTerm() == null) {
			return names;
		}
		for (String part : filter.searchTerm().split("[,;]")) {
			String whole = ApiBrLabelTranslator.technologyOf(part);
			if (whole != null) {
				names.add(whole);
				continue;
			}
			for (String word : part.trim().split("\\s+")) {
				String technology = ApiBrLabelTranslator.technologyOf(word);
				if (technology != null) {
					names.add(technology);
				}
			}
		}
		return names;
	}

	URI buildUri(int page, String labels) {
		List<String> params = new ArrayList<>();
		if (this.properties.lang() != null && !this.properties.lang().isBlank()) {
			params.add("lang=" + encode(this.properties.lang().trim()));
		}
		params.add("per_page=" + this.properties.perPage());
		params.add("page=" + page);
		if (labels != null) {
			params.add("labels=" + labels);
		}
		String base = this.properties.baseUrl().replaceAll("/+$", "");
		return URI.create(base + "/issues?" + String.join("&", params));
	}

	private static String encode(String value) {
		// URLEncoder writes a space as "+"; in a query "%20" is the safer way
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

	/** One page, with the retries of a 429. Returns only 2xx answers (204 included). */
	private HttpResponse<String> getPage(int page, String labels) {
		URI uri = buildUri(page, labels);
		int retries = 0;
		while (true) {
			HttpResponse<String> response = send(uri);
			int status = response.statusCode();
			if (status >= 200 && status < 300) {
				return response;
			}
			if (status == 429) {
				Duration delay = retryDelay(response);
				if (delay.compareTo(this.properties.maxRetryWait()) > 0) {
					// Too long to wait here; the caller tries again in its next round
					throw new JobSourceException("API BR rate limited, retry after " + delay.toSeconds() + " s");
				}
				// Also holds back the next calls, not only this one
				blockFor(delay);
				if (retries < this.properties.maxRetries()) {
					retries++;
					continue;
				}
			}
			throw new JobSourceException(
					"API BR answered with status " + status + (status == 429 ? " after " + retries + " retries" : ""));
		}
	}

	/**
	 * The list of issues of a page. The body is expected to be a JSON array; an object
	 * holding the array under {@code issues}, {@code items}, {@code data} or
	 * {@code results} is accepted too. Null for an empty body.
	 */
	private JsonNode itemsOf(String body) {
		if (body == null || body.isBlank()) {
			return null;
		}
		JsonNode root;
		try {
			root = this.jsonMapper.readTree(body);
		}
		catch (JacksonException ex) {
			throw new JobSourceException("API BR answered with an unreadable list", ex);
		}
		if (root.isArray()) {
			return root;
		}
		if (root.isObject()) {
			for (String name : List.of("issues", "items", "data", "results")) {
				JsonNode candidate = root.get(name);
				if (candidate != null && candidate.isArray()) {
					return candidate;
				}
			}
		}
		throw new JobSourceException("API BR answered with a list in an unexpected format");
	}

	/**
	 * {@code repository.full_name}; a plain string is accepted too. Null when missing.
	 */
	private static String repositoryOf(JsonNode item) {
		if (item == null || !item.isObject()) {
			return null;
		}
		JsonNode repository = item.get("repository");
		if (repository == null) {
			return null;
		}
		if (repository.isString()) {
			return ApiBrJobMapper.text(repository);
		}
		return ApiBrJobMapper.text(repository.get("full_name"));
	}

	/** Repositories are compared ignoring case, as GitHub does. */
	private boolean isWanted(String repository) {
		String name = (repository == null) ? null : repository.toLowerCase(Locale.ROOT);
		List<String> include = this.properties.repositories();
		if (!include.isEmpty() && (name == null || !containsIgnoringCase(include, name))) {
			return false;
		}
		return name == null || !containsIgnoringCase(this.properties.excludeRepositories(), name);
	}

	private static boolean containsIgnoringCase(List<String> names, String lowerCaseName) {
		return names.stream().anyMatch((candidate) -> candidate.trim().toLowerCase(Locale.ROOT).equals(lowerCaseName));
	}

	private static Integer number(HttpResponse<String> response, String header) {
		return response.headers().firstValue(header).map((value) -> {
			try {
				return Integer.valueOf(value.trim());
			}
			catch (NumberFormatException ex) {
				return null;
			}
		}).orElse(null);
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
			throw new JobSourceException("Could not reach API BR: " + ex.getClass().getSimpleName(), ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new JobSourceException("Interrupted while waiting for API BR", ex);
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
			throw new JobSourceException("Interrupted while waiting for API BR", ex);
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
