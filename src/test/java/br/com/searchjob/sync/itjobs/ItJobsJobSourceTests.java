package br.com.searchjob.sync.itjobs;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.SearchKeys;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the client against a local HTTP server that answers with invented JSON that
 * follows the public documentation of ITJobs.pt. Nothing here ever reaches the real API,
 * and the key used is an invented one.
 */
@Timeout(30)
class ItJobsJobSourceTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

	private static final String FAKE_KEY = "chave-inventada-123";

	private static final String ONE_JOB = """
			{
			  "total": 686,
			  "page": 1,
			  "limit": 50,
			  "query": "java",
			  "results": [
			    {
			      "id": 127117,
			      "company": {
			        "id": 519,
			        "name": "Empresa Ficticia",
			        "description": "...",
			        "address": "Rua Inventada 1, Lisboa",
			        "phone": "210000000",
			        "email": "contacto@exemplo.invalid",
			        "url": "http://exemplo.invalid",
			        "slug": "empresa-ficticia"
			      },
			      "companyId": 519,
			      "title": " Programador Java de Teste ",
			      "body": "<p>Descricao inventada</p>",
			      "ref": "",
			      "salaryMin": 11000,
			      "salaryMax": 17000,
			      "workModel": 1,
			      "types": [ { "id": "1", "name": "Full Time" } ],
			      "contracts": [ { "id": "1", "name": "Contrato a termo" } ],
			      "locations": [ { "id": "14", "name": "Lisboa" } ],
			      "publishedAt": "2026-11-09 10:28:33",
			      "updatedAt": "2026-11-09 10:28:33",
			      "slug": "programador-java-de-teste",
			      "url": "https://www.itjobs.pt/oferta/127117/programador-java-de-teste",
			      "campo_que_nao_existia": { "a": 1 }
			    }
			  ]
			}
			""";

	private HttpServer server;

	private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();

	private final List<Received> received = new CopyOnWriteArrayList<>();

	private final List<Duration> sleeps = new ArrayList<>();

	private final List<ItJobsJobSource> clients = new ArrayList<>();

	@BeforeEach
	void startServer() throws IOException {
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.server.createContext("/", this::handle);
		this.server.start();
	}

	/** Every client of a test is closed at the end of it. */
	private ItJobsJobSource closedAfterTheTest(ItJobsJobSource client) {
		this.clients.add(client);
		return client;
	}

	@AfterEach
	void stopServer() {
		this.clients.forEach(ItJobsJobSource::close);
		this.server.stop(0);
	}

	private record Reply(int status, String body, Map<String, String> headers) {

		static Reply ok(String body) {
			return new Reply(200, body, Map.of());
		}

		static Reply status(int status) {
			return new Reply(status, "", Map.of());
		}

	}

	private record Received(String method, String path, String rawQuery, String contentType, String userAgent,
			String body) {

		/** The decoded fields of the form body. */
		Map<String, String> form() {
			Map<String, String> fields = new LinkedHashMap<>();
			for (String pair : this.body.split("&")) {
				String[] parts = pair.split("=", 2);
				fields.put(parts[0], URLDecoder.decode((parts.length > 1) ? parts[1] : "", StandardCharsets.UTF_8));
			}
			return fields;
		}

	}

	private void handle(HttpExchange exchange) throws IOException {
		String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		this.received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
				exchange.getRequestURI().getRawQuery(), exchange.getRequestHeaders().getFirst("Content-Type"),
				exchange.getRequestHeaders().getFirst("User-Agent"), requestBody));
		Reply reply = this.replies.poll();
		if (reply == null) {
			reply = Reply.status(500);
		}
		reply.headers().forEach((name, value) -> exchange.getResponseHeaders().add(name, value));
		if (reply.status() == 204 || reply.body().isEmpty()) {
			exchange.sendResponseHeaders(reply.status(), -1);
		}
		else {
			byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(reply.status(), bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		}
		exchange.close();
	}

	private String baseUrl() {
		return "http://127.0.0.1:" + this.server.getAddress().getPort();
	}

	private ItJobsProperties properties(String baseUrl, boolean enabled, String apiKey, int pageSize, int maxPages,
			Duration minInterval, int maxRetries, Duration backoff, Duration maxRetryWait) {
		return new ItJobsProperties(baseUrl, enabled, apiKey, pageSize, maxPages, minInterval, maxRetries, backoff,
				maxRetryWait, Duration.ofSeconds(5));
	}

	private ItJobsJobSource source(ItJobsProperties properties) {
		return closedAfterTheTest(
				new ItJobsJobSource(properties, CLOCK, JsonMapper.builder().build(), this.sleeps::add));
	}

	private ItJobsJobSource source(int pageSize, int maxPages, Duration minInterval, int maxRetries, Duration backoff,
			Duration maxRetryWait) {
		return source(properties(baseUrl(), true, FAKE_KEY, pageSize, maxPages, minInterval, maxRetries, backoff,
				maxRetryWait));
	}

	/** Several pages, no wait between them. */
	private ItJobsJobSource sourceWithPages(int pageSize, int maxPages) {
		return source(pageSize, maxPages, Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2));
	}

	private ItJobsJobSource source() {
		return sourceWithPages(50, 1);
	}

	/** The wait is counted from the 429, so it is a little less than the asked time. */
	private static void assertAbout(Duration actual, Duration expected) {
		assertThat(actual).isBetween(expected.minusSeconds(2), expected);
	}

	/** A page with the given ids, as the documentation shows it. */
	private static String page(int total, int... ids) {
		StringBuilder results = new StringBuilder();
		for (int id : ids) {
			if (results.length() > 0) {
				results.append(',');
			}
			results.append("{\"id\":").append(id).append(",\"title\":\"Vaga ").append(id).append("\"}");
		}
		return "{\"total\":" + total + ",\"results\":[" + results + "]}";
	}

	@Test
	void withoutSearchTermItUsesTheListEndpointWithAFormPost() {
		this.replies.add(Reply.ok(page(1, 1)));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(1);
		Received request = this.received.get(0);
		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.path()).isEqualTo("/job/list.json");
		assertThat(request.contentType()).isEqualTo("application/x-www-form-urlencoded");
		assertThat(request.form()).containsExactly(Map.entry("api_key", FAKE_KEY), Map.entry("limit", "50"),
				Map.entry("page", "1"));
	}

	@Test
	void withSearchTermItUsesTheSearchEndpointAndSendsQ() {
		this.replies.add(Reply.ok(page(1, 1)));

		source().fetchLatest(new JobFilter(null, null, null, null, "java, spring"));

		Received request = this.received.get(0);
		assertThat(request.path()).isEqualTo("/job/search.json");
		assertThat(request.form()).containsEntry("q", "java, spring").containsEntry("page", "1");
	}

	@Test
	void theKeyGoesOnlyInTheBodyNeverInTheAddress() {
		this.replies.add(Reply.ok(page(1, 1)));

		source().fetchLatest(new JobFilter(null, null, null, null, "java"));

		assertThat(this.received.get(0).rawQuery()).isNull();
		assertThat(this.received.get(0).path()).doesNotContain(FAKE_KEY);
		assertThat(this.received.get(0).form()).containsEntry("api_key", FAKE_KEY);
	}

	@Test
	void contractTypesBecomeTheContractFilterAndTheOtherFiltersStayOnOurSide() {
		this.replies.add(Reply.ok(page(1, 1)));
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR), Set.of(Area.BACKEND), Set.of(WorkMode.REMOTE),
				Set.of(ContractType.PJ, ContractType.CLT), "java");

		source().fetchLatest(filter);

		assertThat(this.received.get(0).form()).containsEntry("contract", "1,2,4")
			.containsOnlyKeys("api_key", "q", "limit", "page", "contract");
	}

	@Test
	void blankSearchTermAndNoContractSendNothingExtra() {
		this.replies.add(Reply.ok(page(1, 1)));

		source().fetchLatest(new JobFilter(null, null, null, null, "   "));

		assertThat(this.received.get(0).path()).isEqualTo("/job/list.json");
		assertThat(this.received.get(0).form()).doesNotContainKeys("q", "contract");
	}

	@Test
	void baseUrlWithTrailingSlashStillWorks() {
		this.replies.add(Reply.ok(page(1, 1)));
		ItJobsProperties properties = properties(baseUrl() + "/", true, FAKE_KEY, 50, 1, Duration.ZERO, 0,
				Duration.ZERO, Duration.ZERO);

		source(properties).fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).path()).isEqualTo("/job/list.json");
	}

	@Test
	void sendsAGenericUserAgentWithoutPersonalData() {
		this.replies.add(Reply.ok(page(1, 1)));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).userAgent()).isEqualTo("search-job/0.1 (study project)").doesNotContain("@");
	}

	@Test
	void parsesTheEnvelopeAndMapsTheJobsIgnoringUnknownFieldsAndContactData() {
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.totalInSource()).isEqualTo(686);
		assertThat(result.jobs()).hasSize(1);
		Job job = result.jobs().get(0);
		assertThat(job.getSource()).isEqualTo(Source.ITJOBS);
		assertThat(job.getExternalId()).isEqualTo("127117");
		assertThat(job.getTitle()).isEqualTo("Programador Java de Teste");
		assertThat(job.getCompany()).isEqualTo("Empresa Ficticia");
		assertThat(job.getPlatform()).isEqualTo("ITJOBS");
		assertThat(job.getSlug()).isEqualTo("programador-java-de-teste");
		assertThat(job.getUrl()).isEqualTo("https://www.itjobs.pt/oferta/127117/programador-java-de-teste");
		assertThat(job.getDescription()).isEqualTo("<p>Descricao inventada</p>");
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.getContractType()).isEqualTo(ContractType.CLT);
		assertThat(job.getCity()).isEqualTo("Lisboa");
		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 11, 9, 10, 28, 33));
		assertThat(job.isActive()).isTrue();
		assertThat(job.getSyncedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 12, 0));
		assertThat(job.getSalaryMin()).isNull();
		assertThat(job.getSalaryMax()).isNull();
		assertThat(job.getLevel()).isNull();
		assertThat(job.getArea()).isNull();
	}

	@Test
	void jobIdAndWorkModelAlsoAcceptTextInsteadOfNumbers() {
		this.replies.add(Reply.ok("""
				{"total": 1, "results": [
				  {"id": "55", "title": "Vaga", "workModel": "2", "locations": [{"id": 14, "name": "Porto"}]}
				]}
				"""));

		Job job = source().fetchLatest(JobFilter.empty()).jobs().get(0);

		assertThat(job.getExternalId()).isEqualTo("55");
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.HYBRID);
		assertThat(job.getCity()).isEqualTo("Porto");
	}

	@Test
	void skipsItemsWithoutIdOrTitleAndNullItems() {
		this.replies.add(Reply.ok("""
				{"total": 4, "results": [
				  null,
				  {"title": "Sem id"},
				  {"id": 2, "title": ""},
				  {"id": 3, "title": "Vaga boa"}
				]}
				"""));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("3");
		assertThat(result.totalInSource()).isEqualTo(4);
	}

	@Test
	void totalWithoutTheTotalFieldCountsTheItemsReadBeforeDiscardingInvalidOnes() {
		this.replies.add(Reply.ok("""
				{"results": [{"title": "Sem id"}, {"id": 3, "title": "Vaga boa"}]}
				"""));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(result.totalInSource()).isEqualTo(2);
	}

	@Test
	void emptyResultsAndNoContentMeanNoJobs() {
		this.replies.add(Reply.ok("{\"total\": 0, \"results\": []}"));
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.status(200));

		for (int i = 0; i < 3; i++) {
			JobSearchResult result = source().fetchLatest(JobFilter.empty());
			assertThat(result.jobs()).isEmpty();
			assertThat(result.totalInSource()).isZero();
		}
	}

	@Test
	void readsPagesInOrderUntilTheTotalIsReached() {
		this.replies.add(Reply.ok(page(5, 10, 9)));
		this.replies.add(Reply.ok(page(5, 8, 7)));
		this.replies.add(Reply.ok(page(5, 6)));

		JobSearchResult result = sourceWithPages(2, 10).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(3);
		assertThat(this.received).extracting((request) -> request.form().get("page")).containsExactly("1", "2", "3");
		assertThat(this.received).extracting((request) -> request.form().get("limit")).containsOnly("2");
		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("10", "9", "8", "7", "6");
		assertThat(result.totalInSource()).isEqualTo(5);
	}

	@Test
	void stopsAtTheMaximumNumberOfPages() {
		this.replies.add(Reply.ok(page(100, 10, 9)));
		this.replies.add(Reply.ok(page(100, 8, 7)));
		this.replies.add(Reply.ok(page(100, 6, 5)));

		JobSearchResult result = sourceWithPages(2, 2).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(4);
		assertThat(result.totalInSource()).isEqualTo(100);
	}

	@Test
	void stopsWhenAPageComesEmptyEvenIfTheTotalPromisedMore() {
		this.replies.add(Reply.ok(page(100, 10, 9)));
		this.replies.add(Reply.ok(page(100)));
		this.replies.add(Reply.ok(page(100, 8)));

		JobSearchResult result = sourceWithPages(2, 10).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(2);
	}

	@Test
	void keepsReadingWhenTheApiReturnsLessThanTheRequestedLimit() {
		// The API may cap the limit; only the total and an empty page end the reading
		this.replies.add(Reply.ok(page(3, 3)));
		this.replies.add(Reply.ok(page(3, 2)));
		this.replies.add(Reply.ok(page(3, 1)));

		JobSearchResult result = sourceWithPages(50, 10).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(3);
		assertThat(result.jobs()).hasSize(3);
	}

	@Test
	void sameJobOnTwoPagesIsReturnedOnce() {
		this.replies.add(Reply.ok(page(4, 10, 9)));
		this.replies.add(Reply.ok(page(4, 9, 8)));

		JobSearchResult result = sourceWithPages(2, 10).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("10", "9", "8");
	}

	@Test
	void retriesAfter429UsingTheRetryAfterHeader() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(7));
		assertThat(result.jobs()).hasSize(1);
	}

	@Test
	void retriesAfter429UsingTheBackoffWhenThereIsNoRetryAfter() {
		this.replies.add(Reply.status(429));
		this.replies.add(Reply.ok(ONE_JOB));

		source(50, 1, Duration.ZERO, 3, Duration.ofSeconds(42), Duration.ofMinutes(2)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(42));
	}

	@Test
	void retryAfterAsHttpDateIsRelativeToTheClock() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "Tue, 10 Nov 2026 12:00:30 GMT")));
		this.replies.add(Reply.ok(ONE_JOB));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(30));
	}

	@Test
	void persistent429ThrowsAfterTheConfiguredRetries() {
		for (int i = 0; i < 5; i++) {
			this.replies.add(Reply.status(429));
		}
		ItJobsJobSource source = source(50, 1, Duration.ZERO, 2, Duration.ofSeconds(1), Duration.ofMinutes(2));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("429");

		assertThat(this.received).hasSize(3);
		assertThat(this.sleeps).hasSize(2);
	}

	@Test
	void retryAfterAboveTheCapThrowsWithoutWaitingOrRetrying() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "300")));
		this.replies.add(Reply.ok(ONE_JOB));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("ITJobs rate limited, retry after 300 s");

		assertThat(this.received).hasSize(1);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void a429InTheMiddleOfThePagesIsRetriedWithoutLosingThePagesAlreadyRead() {
		this.replies.add(Reply.ok(page(3, 3, 2)));
		this.replies.add(Reply.status(429));
		this.replies.add(Reply.ok(page(3, 1)));

		JobSearchResult result = sourceWithPages(2, 10).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(3);
		assertThat(this.received).hasSize(3);
		assertThat(this.received.get(1).form().get("page")).isEqualTo("2");
		assertThat(this.received.get(2).form().get("page")).isEqualTo("2");
	}

	@Test
	void waitsTheMinimumIntervalBetweenRequests() {
		this.replies.add(Reply.ok(page(2, 2)));
		this.replies.add(Reply.ok(page(2, 1)));

		source(1, 10, Duration.ofHours(1), 3, Duration.ofSeconds(30), Duration.ofMinutes(2))
			.fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).hasSize(1);
		assertThat(this.sleeps.get(0)).isGreaterThan(Duration.ofMinutes(59)).isLessThanOrEqualTo(Duration.ofHours(1));
	}

	@Test
	void serverErrorThrowsWithoutRetrying() {
		this.replies.add(Reply.status(500));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("500");

		assertThat(this.received).hasSize(1);
	}

	@Test
	void rejectedKeyThrowsWithAHintAndNeverShowsTheKey() {
		this.replies.add(Reply.status(401));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("401")
			.hasMessageContaining("ITJOBS_API_KEY")
			.hasMessageNotContaining(FAKE_KEY);
	}

	@Test
	void errorInTheBodyEvenWithStatus200ThrowsWithAFixedMessageWithoutTheTextOfTheSource() {
		// The message of the exception ends in sync_run.message: the text that came from
		// the
		// source stays out of it (it goes to the log only)
		this.replies.add(Reply.ok("{\"error\":{\"message\":\"Invalid api key. Texto do servidor\"}}"));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("ITJobs returned an error (see the application log)")
			.hasMessageNotContaining("Invalid api key");
	}

	@Test
	void unreadableJsonThrows() {
		this.replies.add(Reply.ok("isto nao e json"));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("unreadable");
	}

	@Test
	void unreachableServerThrows() {
		ItJobsJobSource source = source();
		this.server.stop(0);

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageNotContaining(FAKE_KEY);
	}

	@Test
	void disabledSourceThrowsInEnglishWithoutAnyRequest() {
		ItJobsJobSource source = source(properties(baseUrl(), false, FAKE_KEY, 50, 1, Duration.ZERO, 3,
				Duration.ofSeconds(30), Duration.ofMinutes(2)));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("ITJobs source is disabled (sync.itjobs.enabled=false)");

		assertThat(this.received).isEmpty();
	}

	@Test
	void enabledWithoutAKeyBehavesAsDisabledAndAsksForTheVariable() {
		for (String key : new String[] { null, "", "   " }) {
			ItJobsJobSource source = source(properties(baseUrl(), true, key, 50, 1, Duration.ZERO, 3,
					Duration.ofSeconds(30), Duration.ofMinutes(2)));

			assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
				.hasMessage("ITJobs source has no API key: set the ITJOBS_API_KEY environment variable");
		}

		assertThat(this.received).isEmpty();
	}

	@Test
	@Timeout(120) // 300 clients take about 20 s on a busy machine
	void closedSourcesDoNotHoldBackTheNextOnes() {
		// More than the 256 open clients that made the next request hang forever
		for (int i = 0; i < 300; i++) {
			this.replies.add(Reply.ok(page(1, 1)));
			try (ItJobsJobSource source = source()) {
				source.fetchLatest(JobFilter.empty());
			}
		}

		assertThat(this.received).hasSize(300);
	}

	@Test
	void sourceIsItJobs() {
		assertThat(source().source()).isEqualTo(Source.ITJOBS);
	}

	@Test
	void theKeyDoesNotAppearWhenTheSettingsArePrinted() {
		ItJobsProperties properties = properties(baseUrl(), true, FAKE_KEY, 50, 1, Duration.ZERO, 3,
				Duration.ofSeconds(30), Duration.ofMinutes(2));

		assertThat(properties.toString()).doesNotContain(FAKE_KEY).contains("apiKey=***");
	}

	// ---- truncated (overflow): the source says whether it left jobs behind

	@Test
	void readingEndedByTheTotalIsNotTruncated() {
		this.replies.add(Reply.ok(page(3, 3, 2)));
		this.replies.add(Reply.ok(page(3, 1)));

		JobSearchResult result = sourceWithPages(2, 10).fetchLatest(JobFilter.empty());

		assertThat(result.truncated()).isFalse();
	}

	@Test
	void readingEndedByAnEmptyPageIsNotTruncated() {
		this.replies.add(Reply.ok(page(100, 10, 9)));
		this.replies.add(Reply.ok(page(100)));

		assertThat(sourceWithPages(2, 10).fetchLatest(JobFilter.empty()).truncated()).isFalse();
	}

	@Test
	void stoppingAtTheMaximumNumberOfPagesWithMoreJobsLeftIsTruncated() {
		this.replies.add(Reply.ok(page(100, 10, 9)));
		this.replies.add(Reply.ok(page(100, 8, 7)));

		JobSearchResult result = sourceWithPages(2, 2).fetchLatest(JobFilter.empty());

		assertThat(result.truncated()).isTrue();
	}

	// ---- normalize (the same request must share one search)

	@Test
	void normalizeKeepsOnlyWhatTheApiReceives() {
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR), Set.of(Area.BACKEND), Set.of(WorkMode.REMOTE),
				Set.of(ContractType.PJ), "java");

		JobFilter normalized = source().normalize(filter);

		assertThat(normalized).isEqualTo(new JobFilter(null, null, null, Set.of(ContractType.PJ), "java"));
		assertThat(source().normalize(normalized)).isEqualTo(normalized);
	}

	@Test
	void filtersThatDifferOnlyInIgnoredFieldsGiveTheSameSearchKey() {
		ItJobsJobSource source = source();
		JobFilter junior = new JobFilter(Set.of(Level.JUNIOR), null, Set.of(WorkMode.REMOTE), null, "java");
		JobFilter senior = new JobFilter(Set.of(Level.SENIOR), Set.of(Area.DATA), null, null, "java");

		assertThat(SearchKeys.of(Source.ITJOBS, source.normalize(junior)))
			.isEqualTo(SearchKeys.of(Source.ITJOBS, source.normalize(senior)));
	}

	@Test
	void disabledHintTellsWhatToTurnOn() {
		ItJobsJobSource off = source(properties(baseUrl(), false, FAKE_KEY, 50, 1, Duration.ZERO, 3,
				Duration.ofSeconds(30), Duration.ofMinutes(2)));
		ItJobsJobSource withoutKey = source(properties(baseUrl(), true, null, 50, 1, Duration.ZERO, 3,
				Duration.ofSeconds(30), Duration.ofMinutes(2)));

		assertThat(off.disabledHint()).contains("sync.itjobs.enabled=true").contains("ITJOBS_API_KEY");
		assertThat(withoutKey.disabledHint()).contains("ITJOBS_API_KEY").doesNotContain("sync.itjobs.enabled");
	}

}
