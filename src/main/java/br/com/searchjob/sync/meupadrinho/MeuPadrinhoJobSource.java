package br.com.searchjob.sync.meupadrinho;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.sync.JobDetails;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.JobSourceRateLimitedException;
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
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Reads the first page ({@code page=0}) of the job list of Meu Padrinho. Only that page
 * is free there, so this client never asks for another one. It keeps a minimum interval
 * between requests and retries a 429 (using Retry-After when it comes).
 * <p>
 * It also reads the detail and the technologies of one job already saved, and asks
 * whether it is still open ({@code vaga_encerrada} of the detail). These calls go one at
 * a time, with the same interval and the same 429 handling.
 */
public class MeuPadrinhoJobSource implements JobSource, AutoCloseable {

	private static final Logger log = LoggerFactory.getLogger(MeuPadrinhoJobSource.class);

	/** The list has 10 jobs per page and the size cannot be changed. */
	static final int PAGE_SIZE = 10;

	/** Id of a job in the source: letters, digits, hyphen and underscore. */
	private static final Pattern NANO_ID = Pattern.compile("[A-Za-z0-9_-]{1,50}");

	private static final String USER_AGENT = "search-job/0.1 (study project)";

	private final MeuPadrinhoProperties properties;

	private final MeuPadrinhoJobMapper mapper;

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

	public MeuPadrinhoJobSource(MeuPadrinhoProperties properties, Clock clock, JsonMapper jsonMapper) {
		this(properties, clock, jsonMapper, Thread::sleep);
	}

	MeuPadrinhoJobSource(MeuPadrinhoProperties properties, Clock clock, JsonMapper jsonMapper, Sleeper sleeper) {
		this.properties = properties;
		this.clock = clock;
		this.jsonMapper = jsonMapper;
		this.sleeper = sleeper;
		this.mapper = new MeuPadrinhoJobMapper(clock);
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
		return Source.MEU_PADRINHO;
	}

	@Override
	public boolean enabled() {
		return this.properties.enabled();
	}

	@Override
	public int pageSize() {
		return PAGE_SIZE;
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		requireEnabled();
		HttpResponse<String> response = call(buildUri(filter));
		if (response.statusCode() == 204) {
			return JobSearchResult.empty();
		}
		return parse(response.body());
	}

	@Override
	public boolean supportsDetails() {
		return true;
	}

	/**
	 * Reads the detail ({@code GET /vagas/{nano_id}}) and the technologies ({@code GET
	 * /vagas/{nano_id}/tecnologias}) of one job: two requests, both spaced by the minimum
	 * interval. If the technologies cannot be read the whole detail fails (it is tried
	 * again in the next run), except for a 204 or 404 there, which means the job has no
	 * technologies.
	 */
	@Override
	public Optional<JobDetails> fetchDetails(Job job) {
		requireEnabled();
		URI detailUri = jobUri(job, "");
		HttpResponse<String> response = call(detailUri);
		if (response.statusCode() == 204 || isBlank(response.body())) {
			return Optional.empty();
		}
		MeuPadrinhoDetailResponse.Detail detail = read(response.body(), MeuPadrinhoDetailResponse.Detail.class,
				"job detail");
		List<String> technologies = List.of();
		HttpResponse<String> technologiesResponse = call(jobUri(job, "/tecnologias"), 404);
		if (technologiesResponse.statusCode() != 204 && technologiesResponse.statusCode() != 404
				&& !isBlank(technologiesResponse.body())) {
			MeuPadrinhoDetailResponse.Technologies parsed = read(technologiesResponse.body(),
					MeuPadrinhoDetailResponse.Technologies.class, "job technologies");
			technologies = (parsed.technologies() != null) ? parsed.technologies() : List.of();
		}
		return Optional.of(MeuPadrinhoDetailMapper.toDetails(detail, technologies));
	}

	@Override
	public boolean supportsOpenCheck() {
		return true;
	}

	/**
	 * Reads {@code vaga_encerrada} from the detail; empty if the detail does not have it.
	 */
	@Override
	public Optional<Boolean> isOpen(Job job) {
		requireEnabled();
		HttpResponse<String> response = call(jobUri(job, ""));
		if (response.statusCode() == 204 || isBlank(response.body())) {
			return Optional.empty();
		}
		MeuPadrinhoDetailResponse.Detail detail = read(response.body(), MeuPadrinhoDetailResponse.Detail.class,
				"job detail");
		return Optional.ofNullable(detail.closed()).map((closed) -> !closed);
	}

	private void requireEnabled() {
		if (!this.properties.enabled()) {
			throw new JobSourceDisabledException("Meu Padrinho source is disabled");
		}
	}

	/** Address of one job; the id is checked because it comes from our own database. */
	private URI jobUri(Job job, String suffix) {
		String id = job.getExternalId();
		if (id == null || !NANO_ID.matcher(id).matches()) {
			throw new JobSourceException("Job has no valid Meu Padrinho id");
		}
		String base = this.properties.baseUrl().replaceAll("/+$", "");
		return URI.create(base + "/vagas/" + id + suffix);
	}

	private <T> T read(String body, Class<T> type, String what) {
		try {
			T value = this.jsonMapper.readValue(body, type);
			if (value == null) {
				throw new JobSourceException("Meu Padrinho answered with an empty " + what);
			}
			return value;
		}
		catch (JacksonException ex) {
			throw new JobSourceException("Meu Padrinho answered with an unreadable " + what, ex);
		}
	}

	/** Sends the request; any 2xx (204 included) is returned, any other status fails. */
	private HttpResponse<String> call(URI uri) {
		return call(uri, 0);
	}

	/**
	 * Like {@link #call(URI)}, but the status {@code tolerated} is returned, not thrown.
	 */
	private HttpResponse<String> call(URI uri, int tolerated) {
		int retries = 0;
		while (true) {
			HttpResponse<String> response = send(uri);
			int status = response.statusCode();
			if ((status >= 200 && status < 300) || status == tolerated) {
				return response;
			}
			if (status == 429) {
				Duration delay = retryDelay(response);
				if (delay.compareTo(this.properties.maxRetryWait()) > 0) {
					// Too long to wait here; the caller tries again in its next round
					throw new JobSourceRateLimitedException(
							"Meu Padrinho rate limited, retry after " + delay.toSeconds() + " s");
				}
				// Also holds back the next calls, not only this one
				blockFor(delay);
				if (retries < this.properties.maxRetries()) {
					retries++;
					continue;
				}
				throw new JobSourceRateLimitedException(
						"Meu Padrinho answered with status 429 after " + retries + " retries");
			}
			throw new JobSourceException("Meu Padrinho answered with status " + status);
		}
	}

	/**
	 * Builds the request address: always {@code page=0}, and one parameter per value for
	 * each filter.
	 * <p>
	 * Not confirmed against the real API yet: whether several values of the same filter
	 * (for example {@code niveis=Junior&niveis=Pleno}) count as "or", whether the levels
	 * must be written with a capital letter ({@code Junior}) or in lower case, and
	 * whether {@code termoBusca} looks only at the title. Only {@code niveis=junior}
	 * (lower case) and {@code cargos=BACKEND} were seen working. Check this in the first
	 * manual run.
	 */
	URI buildUri(JobFilter filter) {
		List<String> params = new ArrayList<>();
		params.add("page=0");
		add(params, "niveis", filter.levels(), MeuPadrinhoJobSource::levelValue);
		add(params, "cargos", filter.areas(), MeuPadrinhoJobSource::areaValue);
		add(params, "formasTrabalho", filter.workModes(), MeuPadrinhoJobSource::workModeValue);
		add(params, "tiposContratacao", filter.contractTypes(), MeuPadrinhoJobSource::contractValue);
		if (filter.searchTerm() != null) {
			params.add("termoBusca=" + encode(filter.searchTerm()));
		}
		String base = this.properties.baseUrl().replaceAll("/+$", "");
		return URI.create(base + "/vagas?" + String.join("&", params));
	}

	private static <T extends Comparable<T>> void add(List<String> params, String name, Collection<T> values,
			Function<T, String> toApiValue) {
		values.stream().sorted().forEach((value) -> params.add(name + "=" + encode(toApiValue.apply(value))));
	}

	private static String encode(String value) {
		// URLEncoder writes a space as "+"; in a query "%20" is the safer way
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

	static String levelValue(Level level) {
		return switch (level) {
			case INTERN -> "Estagio";
			case JUNIOR -> "Junior";
			case MID -> "Pleno";
			case SENIOR -> "Senior";
			case SPECIALIST -> "Especialista";
			case TECH_LEAD -> "Techlead";
			case STAFF -> "Staff";
			case COORDINATOR -> "Coordenador";
		};
	}

	static String areaValue(Area area) {
		return switch (area) {
			case DATA -> "DADOS";
			case AI -> "IA";
			case PRODUCT -> "PRODUTO";
			default -> area.name();
		};
	}

	static String workModeValue(WorkMode workMode) {
		return switch (workMode) {
			case REMOTE -> "Remoto";
			case ONSITE -> "Presencial";
			case HYBRID -> "Híbrido";
		};
	}

	static String contractValue(ContractType contractType) {
		return switch (contractType) {
			case CLT -> "clt";
			case PJ -> "pj";
		};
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
			throw new JobSourceException("Could not reach Meu Padrinho: " + ex.getClass().getSimpleName(), ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new JobSourceException("Interrupted while waiting for Meu Padrinho", ex);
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
			throw new JobSourceException("Interrupted while waiting for Meu Padrinho", ex);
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

	private JobSearchResult parse(String body) {
		if (body == null || body.isBlank()) {
			return JobSearchResult.empty();
		}
		MeuPadrinhoListResponse envelope;
		try {
			envelope = this.jsonMapper.readValue(body, MeuPadrinhoListResponse.class);
		}
		catch (JacksonException ex) {
			throw new JobSourceException("Meu Padrinho answered with an unreadable list", ex);
		}
		if (envelope == null || envelope.jobs() == null) {
			return JobSearchResult.empty();
		}
		List<Job> jobs = new ArrayList<>();
		for (MeuPadrinhoListResponse.Item item : envelope.jobs()) {
			if (item == null || isBlank(item.nanoId()) || isBlank(item.title())) {
				// A job without id or title cannot be stored
				log.warn("Skipping a Meu Padrinho item without nano_id or title");
				continue;
			}
			jobs.add(this.mapper.toJob(item));
		}
		// Without itens_totais the total is the number of items read, before discarding
		int total = (envelope.totalItems() != null) ? envelope.totalItems() : envelope.jobs().size();
		// Only the first page is read, so a full page means there may be more behind it
		boolean truncated = envelope.jobs().size() >= PAGE_SIZE;
		return new JobSearchResult(jobs, total, Map.of(), truncated, List.of());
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
