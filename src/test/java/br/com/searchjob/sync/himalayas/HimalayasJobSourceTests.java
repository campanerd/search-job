package br.com.searchjob.sync.himalayas;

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
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the client against a local HTTP server that answers with invented JSON. Nothing
 * here ever reaches the real Himalayas. The shape of the envelope ({@code jobs} and
 * {@code totalCount}) is an assumption, not something seen in the real answer.
 */
@Timeout(30)
class HimalayasJobSourceTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

	private HttpServer server;

	private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();

	private final List<Received> received = new CopyOnWriteArrayList<>();

	private final List<Duration> sleeps = new ArrayList<>();

	private final List<HimalayasJobSource> clients = new ArrayList<>();

	@BeforeEach
	void startServer() throws IOException {
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.server.createContext("/", this::handle);
		this.server.start();
	}

	/** Every client of a test is closed at the end of it. */
	private HimalayasJobSource closedAfterTheTest(HimalayasJobSource client) {
		this.clients.add(client);
		return client;
	}

	@AfterEach
	void stopServer() {
		this.clients.forEach(HimalayasJobSource::close);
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

	private record Received(String method, String path, String rawQuery, String userAgent, String authorization) {

	}

	private void handle(HttpExchange exchange) throws IOException {
		this.received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
				exchange.getRequestURI().getRawQuery(), exchange.getRequestHeaders().getFirst("User-Agent"),
				exchange.getRequestHeaders().getFirst("Authorization")));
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
		return "http://127.0.0.1:" + this.server.getAddress().getPort() + "/jobs/api";
	}

	/** Properties for the tests; every setter returns a changed copy. */
	private record Settings(boolean enabled, List<String> countries, boolean excludeWorldwide, int pageSize,
			int maxPages, Duration minInterval, int maxRetries, Duration retryBackoff, Duration maxRetryWait,
			String apiKey) {

		static Settings defaults() {
			return new Settings(true, List.of("PT"), true, 20, 10, Duration.ZERO, 3, Duration.ofSeconds(30),
					Duration.ofMinutes(2), null);
		}

		Settings countries(String... values) {
			return new Settings(this.enabled, List.of(values), this.excludeWorldwide, this.pageSize, this.maxPages,
					this.minInterval, this.maxRetries, this.retryBackoff, this.maxRetryWait, this.apiKey);
		}

		Settings pages(int size, int max) {
			return new Settings(this.enabled, this.countries, this.excludeWorldwide, size, max, this.minInterval,
					this.maxRetries, this.retryBackoff, this.maxRetryWait, this.apiKey);
		}

		Settings retries(int retries, Duration backoff, Duration cap) {
			return new Settings(this.enabled, this.countries, this.excludeWorldwide, this.pageSize, this.maxPages,
					this.minInterval, retries, backoff, cap, this.apiKey);
		}

		Settings interval(Duration value) {
			return new Settings(this.enabled, this.countries, this.excludeWorldwide, this.pageSize, this.maxPages,
					value, this.maxRetries, this.retryBackoff, this.maxRetryWait, this.apiKey);
		}

		Settings disabled() {
			return new Settings(false, this.countries, this.excludeWorldwide, this.pageSize, this.maxPages,
					this.minInterval, this.maxRetries, this.retryBackoff, this.maxRetryWait, this.apiKey);
		}

		Settings worldwide() {
			return new Settings(this.enabled, this.countries, false, this.pageSize, this.maxPages, this.minInterval,
					this.maxRetries, this.retryBackoff, this.maxRetryWait, this.apiKey);
		}

		Settings key(String value) {
			return new Settings(this.enabled, this.countries, this.excludeWorldwide, this.pageSize, this.maxPages,
					this.minInterval, this.maxRetries, this.retryBackoff, this.maxRetryWait, value);
		}

	}

	private HimalayasJobSource source(Settings settings) {
		HimalayasProperties properties = new HimalayasProperties(baseUrl(), settings.enabled(), settings.countries(),
				settings.excludeWorldwide(), "java", settings.pageSize(), 1, settings.maxPages(),
				settings.minInterval(), settings.maxRetries(), settings.retryBackoff(), settings.maxRetryWait(),
				Duration.ofSeconds(5), settings.apiKey());
		return closedAfterTheTest(
				new HimalayasJobSource(properties, CLOCK, JsonMapper.builder().build(), this.sleeps::add));
	}

	private HimalayasJobSource source() {
		return source(Settings.defaults());
	}

	private static String job(String guid) {
		return "{\"guid\": \"" + guid + "\", \"title\": \"Vaga " + guid + "\"}";
	}

	private static String page(Integer total, String... guids) {
		List<String> items = new ArrayList<>();
		for (String guid : guids) {
			items.add(job(guid));
		}
		String totalPart = (total == null) ? "" : ", \"totalCount\": " + total;
		return "{\"jobs\": [" + String.join(",", items) + "]" + totalPart + ", \"offset\": 0, \"extra\": {\"a\": 1}}";
	}

	private static final String ONE_JOB = """
			{
			  "jobs": [
			    {
			      "guid": "https://himalayas.app/companies/empresa-ficticia/jobs/dev-java-1",
			      "title": "Desenvolvedor Java de Teste",
			      "companyName": "Empresa Ficticia",
			      "description": "<p>Texto</p>",
			      "seniority": ["Entry-level"],
			      "categories": ["Backend-Developer"],
			      "pubDate": 1793962200,
			      "expiryDate": 1799000000,
			      "applicationLink": "https://example.com/apply",
			      "campo_novo": "x"
			    }
			  ],
			  "totalCount": 1263,
			  "offset": 0,
			  "limit": 20,
			  "outro_campo": true
			}
			""";

	@Test
	void asksForTheSearchPathOncePerCountryNewestFirstWithoutWorldwideJobs() {
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.status(204));

		source(Settings.defaults().countries("PT", "BR")).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.received).allSatisfy((request) -> {
			assertThat(request.method()).isEqualTo("GET");
			assertThat(request.path()).isEqualTo("/jobs/api/search");
		});
		assertThat(this.received.get(0).rawQuery())
			.isEqualTo("q=java&country=PT&exclude_worldwide=true&sort=recent&page=1");
		assertThat(this.received.get(1).rawQuery())
			.isEqualTo("q=java&country=BR&exclude_worldwide=true&sort=recent&page=1");
	}

	@Test
	void searchTermOfTheFilterReplacesTheDefaultQueryAndIsEncoded() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(new JobFilter(null, null, null, null, "java spring"));

		assertThat(this.received.get(0).rawQuery()).startsWith("q=java%20spring&country=PT");
	}

	@Test
	void doesNotSendExcludeWorldwideWhenTurnedOff() {
		this.replies.add(Reply.status(204));

		source(Settings.defaults().worldwide()).fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).rawQuery()).isEqualTo("q=java&country=PT&sort=recent&page=1");
	}

	@Test
	void blankCountriesAreIgnoredAndRepeatedOnesAreAskedOnce() {
		this.replies.add(Reply.status(204));

		source(Settings.defaults().countries("PT", " ", "PT")).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(1);
	}

	@Test
	void levelsAreaAndContractFiltersAreNotSentBecauseTheSearchIsBroad() {
		this.replies.add(Reply.status(204));
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR), Set.of(Area.BACKEND), Set.of(WorkMode.REMOTE),
				Set.of(ContractType.CLT), null);

		source().fetchLatest(filter);

		assertThat(this.received.get(0).rawQuery())
			.isEqualTo("q=java&country=PT&exclude_worldwide=true&sort=recent&page=1");
	}

	@Test
	void filterWithoutRemoteGivesNoJobsAndMakesNoRequest() {
		JobFilter filter = new JobFilter(null, null, Set.of(WorkMode.ONSITE, WorkMode.HYBRID), null, null);

		JobSearchResult result = source().fetchLatest(filter);

		assertThat(result.jobs()).isEmpty();
		assertThat(result.totalInSource()).isZero();
		assertThat(this.received).isEmpty();
	}

	@Test
	void filterThatIncludesRemoteStillSearches() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(new JobFilter(null, null, Set.of(WorkMode.REMOTE, WorkMode.HYBRID), null, null));

		assertThat(this.received).hasSize(1);
	}

	@Test
	void sendsAGenericUserAgentWithoutPersonalDataAndNoKeyByDefault() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).userAgent()).isEqualTo("search-job/0.1 (study project)").doesNotContain("@");
		assertThat(this.received.get(0).authorization()).isNull();
	}

	@Test
	void sendsTheOptionalKeyOnlyWhenThereIsOne() {
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.status(204));

		source(Settings.defaults().key("chave-inventada")).fetchLatest(JobFilter.empty());
		source(Settings.defaults().key("   ")).fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).authorization()).isEqualTo("Bearer chave-inventada");
		assertThat(this.received.get(1).authorization()).isNull();
	}

	@Test
	void parsesTheEnvelopeAndMapsTheJobsIgnoringUnknownFields() {
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.totalInSource()).isEqualTo(1263);
		assertThat(result.jobs()).hasSize(1);
		Job job = result.jobs().get(0);
		assertThat(job.getSource()).isEqualTo(Source.HIMALAYAS);
		assertThat(job.getTitle()).isEqualTo("Desenvolvedor Java de Teste");
		assertThat(job.getCompany()).isEqualTo("Empresa Ficticia");
		assertThat(job.getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(job.getArea()).isEqualTo(Area.BACKEND);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.getUrl()).isEqualTo("https://example.com/apply");
		assertThat(job.isActive()).isTrue();
	}

	@Test
	void anAnswerThatIsAPlainListOfJobsIsAccepted() {
		this.replies.add(Reply.ok("[" + job("a") + "," + job("b") + "]"));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b");
		assertThat(result.totalInSource()).isEqualTo(2);
	}

	@Test
	void answerWithoutTheJobsListOrWithAnEmptyOneMeansNoJobs() {
		this.replies.add(Reply.ok("{\"mensagem\": \"nada\"}"));
		this.replies.add(Reply.ok("{\"jobs\": [], \"totalCount\": 0}"));
		this.replies.add(Reply.ok("{\"jobs\": \"x\"}"));

		assertThat(source().fetchLatest(JobFilter.empty()).jobs()).isEmpty();
		assertThat(source().fetchLatest(JobFilter.empty()).jobs()).isEmpty();
		assertThat(source().fetchLatest(JobFilter.empty()).jobs()).isEmpty();
		assertThat(this.received).hasSize(3);
	}

	@Test
	void skipsItemsWithoutGuidOrTitleAndOddItemsAndStillCountsThemInTheTotal() {
		this.replies.add(Reply.ok("""
				{"jobs": [
				  {"title": "Sem guid"},
				  {"guid": "g2"},
				  null,
				  "texto",
				  {"guid": "g5", "title": "Vaga boa", "expiryDate": 1000000000}
				]}
				"""));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("g5");
		assertThat(result.jobs().get(0).isActive()).isFalse();
		assertThat(result.totalInSource()).isEqualTo(5);
	}

	@Test
	void readsTheNextPageWhileThePageIsFullAndStopsAtAShortOne() {
		this.replies.add(Reply.ok(page(null, "a", "b")));
		this.replies.add(Reply.ok(page(null, "c", "d")));
		this.replies.add(Reply.ok(page(null, "e")));

		JobSearchResult result = source(Settings.defaults().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b", "c", "d", "e");
		assertThat(result.totalInSource()).isEqualTo(5);
		assertThat(this.received).extracting(Received::rawQuery)
			.extracting((query) -> query.substring(query.lastIndexOf("page=")))
			.containsExactly("page=1", "page=2", "page=3");
	}

	@Test
	void stopsAtTheCeilingOfPagesEvenIfThereIsMore() {
		this.replies.add(Reply.ok(page(100, "a", "b")));
		this.replies.add(Reply.ok(page(100, "c", "d")));
		this.replies.add(Reply.ok(page(100, "e", "f")));

		JobSearchResult result = source(Settings.defaults().pages(2, 2)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(4);
		assertThat(result.totalInSource()).isEqualTo(100);
	}

	@Test
	void stopsWhenAllTheJobsTheApiReportsWereRead() {
		this.replies.add(Reply.ok(page(4, "a", "b")));
		this.replies.add(Reply.ok(page(4, "c", "d")));
		this.replies.add(Reply.ok(page(4, "e", "f")));

		JobSearchResult result = source(Settings.defaults().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(4);
		assertThat(result.totalInSource()).isEqualTo(4);
	}

	@Test
	void stopsOnAnEmptyPageOrA204() {
		this.replies.add(Reply.ok(page(null, "a", "b")));
		this.replies.add(Reply.status(204));

		JobSearchResult result = source(Settings.defaults().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(2);
	}

	@Test
	void jobInMoreThanOneCountryIsReturnedOnceAndTheTotalsAreAdded() {
		this.replies.add(Reply.ok(page(30, "a", "b")));
		this.replies.add(Reply.ok(page(40, "b", "c")));

		JobSearchResult result = source(Settings.defaults().countries("PT", "BR").pages(20, 1))
			.fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b", "c");
		assertThat(result.totalInSource()).isEqualTo(70);
		assertThat(this.received.get(0).rawQuery()).contains("country=PT");
		assertThat(this.received.get(1).rawQuery()).contains("country=BR");
	}

	@Test
	void keepsWhatWasReadWhenALaterPageFails() {
		this.replies.add(Reply.ok(page(null, "a", "b")));
		this.replies.add(Reply.status(500));

		JobSearchResult result = source(Settings.defaults().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b");
		assertThat(this.received).hasSize(2);
	}

	@Test
	void keepsTheFirstCountryWhenTheSecondOneFailsAndDoesNotTryOthers() {
		this.replies.add(Reply.ok(page(null, "a")));
		this.replies.add(Reply.status(500));

		JobSearchResult result = source(Settings.defaults().countries("PT", "BR", "ES")).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a");
		assertThat(this.received).hasSize(2);
	}

	@Test
	void throwsWhenTheFirstRequestFails() {
		this.replies.add(Reply.status(500));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("500");

		assertThat(this.received).hasSize(1);
	}

	@Test
	void clientErrorsThrow() {
		this.replies.add(Reply.status(401));
		this.replies.add(Reply.status(404));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).hasMessageContaining("401");
		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).hasMessageContaining("404");
	}

	@Test
	void unreadableJsonThrows() {
		this.replies.add(Reply.ok("isto nao e json"));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("unreadable");
	}

	@Test
	void unreachableServerThrows() {
		HimalayasJobSource source = source();
		this.server.stop(0);

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
	}

	@Test
	void disabledSourceThrowsWithoutAnyRequest() {
		HimalayasJobSource source = source(Settings.defaults().disabled());

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("Himalayas source is disabled");

		assertThat(this.received).isEmpty();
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

	/** The wait is counted from the 429, so it is a little less than the asked time. */
	private static void assertAbout(Duration actual, Duration expected) {
		assertThat(actual).isBetween(expected.minusSeconds(2), expected);
	}

	@Test
	void retriesAfter429UsingTheBackoffWhenThereIsNoRetryAfterOrItIsUnreadable() {
		this.replies.add(Reply.status(429));
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "daqui a pouco")));
		this.replies.add(Reply.ok(ONE_JOB));

		source(Settings.defaults().retries(3, Duration.ofSeconds(42), Duration.ofMinutes(2)))
			.fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(3);
		assertThat(this.sleeps).hasSize(2);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(42));
		assertAbout(this.sleeps.get(1), Duration.ofSeconds(42));
	}

	@Test
	void retryAfterAsHttpDateIsRelativeToTheClock() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "Tue, 10 Nov 2026 12:00:30 GMT")));
		this.replies.add(Reply.ok(ONE_JOB));

		source().fetchLatest(JobFilter.empty());

		assertAbout(this.sleeps.get(0), Duration.ofSeconds(30));
	}

	@Test
	void retryAfterInThePastOrNegativeMeansNoWait() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "Tue, 10 Nov 2026 11:00:00 GMT")));
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "-5")));
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(this.received).hasSize(3);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void persistent429ThrowsAfterTheConfiguredRetries() {
		for (int i = 0; i < 5; i++) {
			this.replies.add(Reply.status(429));
		}
		HimalayasJobSource source = source(
				Settings.defaults().retries(2, Duration.ofSeconds(1), Duration.ofMinutes(2)));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("429");

		assertThat(this.received).hasSize(3);
		assertThat(this.sleeps).hasSize(2);
	}

	@Test
	void doesNotRetryWhenMaxRetriesIsZero() {
		this.replies.add(Reply.status(429));
		HimalayasJobSource source = source(
				Settings.defaults().retries(0, Duration.ofSeconds(1), Duration.ofMinutes(2)));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);

		assertThat(this.received).hasSize(1);
	}

	@Test
	void retryAfterAboveTheCapThrowsWithoutWaitingOrRetrying() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "300")));
		this.replies.add(Reply.ok(ONE_JOB));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("Himalayas rate limited, retry after 300 s");

		assertThat(this.received).hasSize(1);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void retryAfterEqualToTheCapIsAccepted() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "120")));
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofMinutes(2));
	}

	@Test
	void a429OnALaterPageKeepsWhatWasReadWhenTheWaitIsTooLong() {
		this.replies.add(Reply.ok(page(null, "a", "b")));
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "900")));

		JobSearchResult result = source(Settings.defaults().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(2);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void waitAfter429AlsoHoldsBackTheNextCall() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		this.replies.add(Reply.status(204));
		HimalayasJobSource source = source(
				Settings.defaults().retries(0, Duration.ofSeconds(30), Duration.ofMinutes(2)));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
		assertThat(this.sleeps).isEmpty();

		source.fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(7));
	}

	@Test
	void waitsTheMinimumIntervalBetweenRequests() {
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.status(204));
		HimalayasJobSource source = source(Settings.defaults().countries("PT", "BR").interval(Duration.ofHours(1)));

		source.fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).hasSize(1);
		assertThat(this.sleeps.get(0)).isGreaterThan(Duration.ofMinutes(59)).isLessThanOrEqualTo(Duration.ofHours(1));
	}

	@Test
	void interruptionWhileWaitingThrowsAndKeepsTheThreadInterrupted() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		HimalayasProperties properties = new HimalayasProperties(baseUrl(), true, List.of("PT"), true, "java", 20, 1,
				10, Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofSeconds(5), null);
		HimalayasJobSource source = closedAfterTheTest(
				new HimalayasJobSource(properties, CLOCK, JsonMapper.builder().build(), (duration) -> {
					throw new InterruptedException("test");
				}));

		try {
			assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
			assertThat(Thread.currentThread().isInterrupted()).isTrue();
		}
		finally {
			Thread.interrupted(); // clears the flag so it does not leak into other tests
		}
	}

	@Test
	void sourceIsHimalayas() {
		assertThat(source().source()).isEqualTo(Source.HIMALAYAS);
	}

	// ---- truncated (overflow) and warnings

	@Test
	void readingThatEndsOnAShortPageOrWithTheTotalIsNotTruncated() {
		this.replies.add(Reply.ok(page(null, "a", "b")));
		this.replies.add(Reply.ok(page(null, "c")));

		JobSearchResult shortPage = source(Settings.defaults().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(shortPage.truncated()).isFalse();
		assertThat(shortPage.warnings()).isEmpty();

		this.replies.add(Reply.ok(page(4, "a", "b")));
		this.replies.add(Reply.ok(page(4, "c", "d")));
		assertThat(source(Settings.defaults().pages(2, 10)).fetchLatest(JobFilter.empty()).truncated()).isFalse();
	}

	@Test
	void stoppingAtTheCeilingOfPagesWithMoreJobsLeftIsTruncated() {
		this.replies.add(Reply.ok(page(100, "a", "b")));
		this.replies.add(Reply.ok(page(100, "c", "d")));

		JobSearchResult result = source(Settings.defaults().pages(2, 2)).fetchLatest(JobFilter.empty());

		assertThat(result.truncated()).isTrue();
	}

	@Test
	void secondCountryFailingKeepsTheFirstButIsTruncatedAndWarnsWithoutTheErrorText() {
		this.replies.add(Reply.ok(page(null, "a")));
		this.replies.add(Reply.status(500));

		JobSearchResult result = source(Settings.defaults().countries("PT", "BR")).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a");
		assertThat(result.truncated()).isTrue();
		assertThat(result.warnings())
			.containsExactly("Himalayas search stopped early at country BR, so some jobs may be missing");
	}

	@Test
	void laterPageFailingIsTruncatedAndWarns() {
		this.replies.add(Reply.ok(page(null, "a", "b")));
		this.replies.add(Reply.status(500));

		JobSearchResult result = source(Settings.defaults().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(result.truncated()).isTrue();
		assertThat(result.warnings()).hasSize(1);
	}

	// ---- normalize (the same request must share one search)

	@Test
	void normalizeClearsWhatHimalayasIgnoresAndWritesTheDefaultQueryWhenThereIsNoTerm() {
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR), Set.of(Area.BACKEND), Set.of(WorkMode.REMOTE),
				Set.of(ContractType.CLT), null);

		JobFilter normalized = source().normalize(filter);

		assertThat(normalized).isEqualTo(new JobFilter(null, null, null, null, "java"));
		assertThat(source().normalize(normalized)).isEqualTo(normalized);
	}

	@Test
	void normalizeKeepsTheTermAndTheWorkModesWhenRemoteIsNotAccepted() {
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR), null, Set.of(WorkMode.ONSITE), null, "Spring");

		assertThat(source().normalize(filter))
			.isEqualTo(new JobFilter(null, null, Set.of(WorkMode.ONSITE), null, "Spring"));
	}

	@Test
	void filtersThatDifferOnlyInIgnoredFieldsGiveTheSameSearchKey() {
		HimalayasJobSource source = source();
		JobFilter junior = new JobFilter(Set.of(Level.JUNIOR), Set.of(Area.BACKEND), Set.of(WorkMode.REMOTE), null,
				null);
		JobFilter senior = new JobFilter(Set.of(Level.SENIOR), null, null, Set.of(ContractType.PJ), "java");

		assertThat(SearchKeys.of(Source.HIMALAYAS, source.normalize(junior)))
			.isEqualTo(SearchKeys.of(Source.HIMALAYAS, source.normalize(senior)));
	}

}
