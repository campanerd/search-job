package br.com.searchjob.sync.meupadrinho;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSource;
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
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/**
 * Reads the first page ({@code page=0}) of the job list of Meu Padrinho. Only that page
 * is free there, so this client never asks for another one. It keeps a minimum interval
 * between requests and retries a 429 (using Retry-After when it comes).
 */
public class MeuPadrinhoJobSource implements JobSource {

	private static final Logger log = LoggerFactory.getLogger(MeuPadrinhoJobSource.class);

	private static final String USER_AGENT = "search-job/0.1 (study project)";

	private final MeuPadrinhoProperties properties;

	private final MeuPadrinhoJobMapper mapper;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	private final Sleeper sleeper;

	private final HttpClient httpClient;

	private long lastRequestNanos;

	private boolean requestedBefore;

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

	@Override
	public Source source() {
		return Source.MEU_PADRINHO;
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		URI uri = buildUri(filter);
		int retries = 0;
		while (true) {
			HttpResponse<String> response = send(uri);
			int status = response.statusCode();
			if (status == 204) {
				return JobSearchResult.empty();
			}
			if (status >= 200 && status < 300) {
				return parse(response.body());
			}
			if (status == 429 && retries < this.properties.maxRetries()) {
				retries++;
				pause(retryDelay(response));
				continue;
			}
			throw new JobSourceException("Meu Padrinho answered with status " + status
					+ (status == 429 ? " after " + retries + " retries" : ""));
		}
	}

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
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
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
		waitMinInterval();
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

	/** Guarantees the minimum interval between the start of two requests. */
	private synchronized void waitMinInterval() {
		if (this.requestedBefore) {
			long elapsed = System.nanoTime() - this.lastRequestNanos;
			Duration remaining = this.properties.minInterval().minusNanos(elapsed);
			if (remaining.isPositive()) {
				pause(remaining);
			}
		}
		this.requestedBefore = true;
		this.lastRequestNanos = System.nanoTime();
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
	 */
	private Duration retryDelay(HttpResponse<String> response) {
		String header = response.headers().firstValue("Retry-After").map(String::trim).orElse(null);
		if (header == null || header.isEmpty()) {
			return this.properties.retryBackoff();
		}
		try {
			return Duration.ofSeconds(Long.parseLong(header));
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
			if (isBlank(item.nanoId()) || isBlank(item.title())) {
				// A job without id or title cannot be stored
				log.warn("Skipping a Meu Padrinho item without nano_id or title");
				continue;
			}
			jobs.add(this.mapper.toJob(item));
		}
		int total = (envelope.totalItems() != null) ? envelope.totalItems() : jobs.size();
		return new JobSearchResult(jobs, total);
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
