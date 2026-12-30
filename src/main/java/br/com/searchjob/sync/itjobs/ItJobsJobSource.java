package br.com.searchjob.sync.itjobs;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.JobSourceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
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
import java.util.TreeSet;

/**
 * Reads the job list of ITJobs.pt (official Portuguese IT job board). It follows the
 * public documentation: a form POST to {@code job/search.json} (with a search term) or
 * {@code job/list.json} (without one), with the key in the body, never in the address.
 * The newest jobs come first, so it reads page after page up to {@code max-pages}. It
 * keeps a minimum interval between requests and retries a 429 (using Retry-After when it
 * comes).
 * <p>
 * Off by default, and it also acts as off while there is no key ({@code ITJOBS_API_KEY}).
 * It only reads and maps; it never saves.
 */
public class ItJobsJobSource implements JobSource, AutoCloseable {

	private static final Logger log = LoggerFactory.getLogger(ItJobsJobSource.class);

	private static final String USER_AGENT = "search-job/0.1 (study project)";

	private final ItJobsProperties properties;

	private final ItJobsJobMapper mapper;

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

	public ItJobsJobSource(ItJobsProperties properties, Clock clock, JsonMapper jsonMapper) {
		this(properties, clock, jsonMapper, Thread::sleep);
	}

	ItJobsJobSource(ItJobsProperties properties, Clock clock, JsonMapper jsonMapper, Sleeper sleeper) {
		this.properties = properties;
		this.clock = clock;
		this.jsonMapper = jsonMapper;
		this.sleeper = sleeper;
		this.mapper = new ItJobsJobMapper(clock);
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
		return Source.ITJOBS;
	}

	@Override
	public boolean enabled() {
		return this.properties.enabled() && this.properties.hasApiKey();
	}

	@Override
	public int pageSize() {
		return this.properties.pageSize();
	}

	@Override
	public String disabledHint() {
		return this.properties.enabled() ? "set the ITJOBS_API_KEY environment variable (the source has no API key)"
				: "set sync.itjobs.enabled=true and the ITJOBS_API_KEY environment variable";
	}

	/**
	 * Only the search term and the contract type reach the API; levels, areas and work
	 * modes are for our side to apply on the saved jobs, so they are cleared.
	 */
	@Override
	public JobFilter normalize(JobFilter filter) {
		return new JobFilter(null, null, null, filter.contractTypes(), filter.searchTerm());
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		if (!this.properties.enabled()) {
			throw new JobSourceDisabledException("ITJobs source is disabled (sync.itjobs.enabled=false)");
		}
		if (!this.properties.hasApiKey()) {
			throw new JobSourceDisabledException(
					"ITJobs source has no API key: set the ITJOBS_API_KEY environment variable");
		}
		URI uri = buildUri(filter);
		// Jobs can move between pages while we read, so the same id may come twice
		Map<String, Job> jobs = new LinkedHashMap<>();
		int read = 0;
		Integer total = null;
		boolean ended = false;
		for (int page = 1; page <= Math.max(1, this.properties.maxPages()); page++) {
			ItJobsResponse envelope = fetchPage(uri, buildForm(filter, page));
			if (envelope == null || envelope.results() == null || envelope.results().isEmpty()) {
				ended = true;
				break;
			}
			if (total == null) {
				total = envelope.total();
			}
			read += envelope.results().size();
			for (ItJobsResponse.Item item : envelope.results()) {
				if (item == null || isBlank(item.id()) || isBlank(item.title())) {
					// A job without id or title cannot be stored
					log.warn("Skipping an ITJobs item without id or title");
					continue;
				}
				jobs.putIfAbsent(item.id().trim(), this.mapper.toJob(item));
			}
			if (total != null && read >= total) {
				ended = true;
				break;
			}
		}
		// Without "ended" the ceiling of pages was reached with more jobs left
		// Without "total" the total is the number of items read, before discarding
		return new JobSearchResult(new ArrayList<>(jobs.values()), (total != null) ? total : read, Map.of(), !ended,
				List.of());
	}

	/**
	 * The address never carries the key or the filter: both go in the form body. With a
	 * search term it is {@code job/search.json} (the {@code q} parameter is required
	 * there); without one it is {@code job/list.json}.
	 */
	URI buildUri(JobFilter filter) {
		String base = this.properties.baseUrl().replaceAll("/+$", "");
		String endpoint = (filter.searchTerm() != null) ? "/job/search.json" : "/job/list.json";
		return URI.create(base + endpoint);
	}

	/**
	 * Form body of one request. Page numbers start at 1. Of our filters, only the search
	 * term and the contract type have a counterpart in the API; levels, areas and work
	 * modes are filtered on our side. Not confirmed against the real API: how a list of
	 * contract ids ({@code contract=1,2}) is read (the documentation says "comma
	 * separated integers") and the highest {@code limit} accepted.
	 */
	String buildForm(JobFilter filter, int page) {
		List<String> params = new ArrayList<>();
		params.add("api_key=" + encode(this.properties.apiKey().trim()));
		if (filter.searchTerm() != null) {
			params.add("q=" + encode(filter.searchTerm()));
		}
		params.add("limit=" + this.properties.pageSize());
		params.add("page=" + page);
		if (!filter.contractTypes().isEmpty()) {
			TreeSet<String> ids = new TreeSet<>();
			for (ContractType type : filter.contractTypes()) {
				ids.addAll(ItJobsJobMapper.contractIds(type));
			}
			params.add("contract=" + encode(String.join(",", ids)));
		}
		return String.join("&", params);
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private ItJobsResponse fetchPage(URI uri, String form) {
		int retries = 0;
		while (true) {
			HttpResponse<String> response = send(uri, form);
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
					throw new JobSourceException("ITJobs rate limited, retry after " + delay.toSeconds() + " s");
				}
				// Also holds back the next calls, not only this one
				blockFor(delay);
				if (retries < this.properties.maxRetries()) {
					retries++;
					continue;
				}
			}
			String hint = (status == 401 || status == 403) ? " (check the ITJOBS_API_KEY value)" : "";
			throw new JobSourceException("ITJobs answered with status " + status + hint
					+ (status == 429 ? " after " + retries + " retries" : ""));
		}
	}

	private HttpResponse<String> send(URI uri, String form) {
		waitForTurn();
		HttpRequest request = HttpRequest.newBuilder(uri)
			.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
			.timeout(this.properties.requestTimeout())
			.header("Content-Type", "application/x-www-form-urlencoded")
			.header("Accept", "application/json")
			.header("User-Agent", USER_AGENT)
			.build();
		try {
			return this.httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}
		catch (IOException ex) {
			throw new JobSourceException("Could not reach ITJobs: " + ex.getClass().getSimpleName(), ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new JobSourceException("Interrupted while waiting for ITJobs", ex);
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
			throw new JobSourceException("Interrupted while waiting for ITJobs", ex);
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

	/**
	 * Reads one page. The documentation shows errors as {@code {"error":{"message":..}}};
	 * it does not say which status goes with it, so an error in the body fails the call
	 * even when the status is 2xx.
	 */
	private ItJobsResponse parse(String body) {
		if (body == null || body.isBlank()) {
			return null;
		}
		ItJobsResponse envelope;
		try {
			envelope = this.jsonMapper.readValue(body, ItJobsResponse.class);
		}
		catch (JacksonException ex) {
			throw new JobSourceException("ITJobs answered with an unreadable list", ex);
		}
		if (envelope != null && envelope.error() != null) {
			// The text came from the source and goes to the log only: the message of the
			// exception ends in sync_run.message, which the screen shows
			String message = envelope.error().message();
			if (message != null && message.length() > 200) {
				message = message.substring(0, 200);
			}
			log.warn("ITJobs returned an error: {}", (message != null) ? message.replaceAll("[\\r\\n]+", " ") : null);
			throw new JobSourceException("ITJobs returned an error (see the application log)");
		}
		return envelope;
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	/** Pauses the current thread; replaced in tests to avoid real waits. */
	@FunctionalInterface
	interface Sleeper {

		void sleep(Duration duration) throws InterruptedException;

	}

}
