package br.com.searchjob.sync.freehire;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.SearchKeys;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the client against a local HTTP server that answers with invented JSON. Nothing
 * here ever reaches the real freehire. The shape of the answer ({@code data} and
 * {@code meta}) comes from the description given to the project, not from a call.
 */
class FreehireJobSourceTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC);

	private HttpServer server;

	private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();

	private final List<Received> received = new CopyOnWriteArrayList<>();

	private final List<Duration> sleeps = new ArrayList<>();

	@BeforeEach
	void startServer() throws IOException {
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.server.createContext("/", this::handle);
		this.server.start();
	}

	@AfterEach
	void stopServer() {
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
		return "http://127.0.0.1:" + this.server.getAddress().getPort() + "/api/v1";
	}

	/**
	 * Properties for the tests; each method changes the value and returns the same
	 * object.
	 */
	private final class Settings {

		boolean enabled = true;

		List<String> countries = List.of("pt", "br");

		int pageSize = 100;

		int maxPages = 3;

		int maxAgeDays = 60;

		Duration minInterval = Duration.ZERO;

		int maxRetries = 3;

		Duration retryBackoff = Duration.ofSeconds(30);

		Duration maxRetryWait = Duration.ofMinutes(2);

		Settings countries(String... values) {
			this.countries = List.of(values);
			return this;
		}

		Settings pages(int size, int max) {
			this.pageSize = size;
			this.maxPages = max;
			return this;
		}

		Settings age(int days) {
			this.maxAgeDays = days;
			return this;
		}

		Settings retries(int retries, Duration backoff, Duration cap) {
			this.maxRetries = retries;
			this.retryBackoff = backoff;
			this.maxRetryWait = cap;
			return this;
		}

		Settings interval(Duration value) {
			this.minInterval = value;
			return this;
		}

		Settings disabled() {
			this.enabled = false;
			return this;
		}

		FreehireProperties properties() {
			return new FreehireProperties(baseUrl(), this.enabled, this.countries, this.pageSize, this.maxPages,
					this.maxAgeDays, this.minInterval, this.maxRetries, this.retryBackoff, this.maxRetryWait,
					Duration.ofSeconds(5));
		}

	}

	private Settings settings() {
		return new Settings();
	}

	private FreehireJobSource source(Settings settings, Supplier<List<String>> technologies) {
		return new FreehireJobSource(settings.properties(), CLOCK, JsonMapper.builder().build(), technologies,
				this.sleeps::add);
	}

	private FreehireJobSource source(Settings settings) {
		return source(settings, List::of);
	}

	private FreehireJobSource source() {
		return source(settings());
	}

	private static String job(String slug) {
		return "{\"public_slug\": \"" + slug + "\", \"title\": \"Vaga " + slug + "\"}";
	}

	private static String page(Integer total, Integer limit, String... slugs) {
		List<String> items = new ArrayList<>();
		for (String slug : slugs) {
			items.add(job(slug));
		}
		return envelope(items, total, limit);
	}

	private static String envelope(List<String> items, Integer total, Integer limit) {
		List<String> meta = new ArrayList<>();
		if (total != null) {
			meta.add("\"total\": " + total);
		}
		if (limit != null) {
			meta.add("\"limit\": " + limit);
		}
		meta.add("\"offset\": 0");
		return "{\"data\": [" + String.join(",", items) + "], \"meta\": {" + String.join(", ", meta)
				+ "}, \"extra\": {\"a\": 1}}";
	}

	private static final String ONE_JOB = """
			{
			  "data": [
			    {
			      "public_slug": "dev-java-junior-ab12",
			      "source": "gupy",
			      "title": "Desenvolvedor Java Junior de Teste",
			      "company": "Empresa Ficticia",
			      "description": "<p>Texto</p>",
			      "apply_url": "https://exemplo.invalid/candidatar",
			      "cities": ["Porto"],
			      "work_mode": "remote",
			      "skills": ["java", "sql-server", "agile", "user-stories"],
			      "experience_level": "junior",
			      "category": "backend",
			      "engagement": ["clt"],
			      "posted_at": "2026-12-14T09:30:00Z",
			      "closed_at": null,
			      "campo_novo": "x"
			    }
			  ],
			  "meta": {"total": 90, "limit": 100, "offset": 0},
			  "outro_campo": true
			}
			""";

	// ---- the address

	@Test
	void asksTheSearchPathOnceForAllTheCountriesNewestFirstWithoutWorldwideJobs() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(1);
		assertThat(this.received.get(0).method()).isEqualTo("GET");
		assertThat(this.received.get(0).path()).isEqualTo("/api/v1/jobs/search");
		assertThat(this.received.get(0).rawQuery()).isEqualTo(
				"countries=pt,br&countries_only=true&sort=posted_at&order=desc&limit=100&offset=0&posted_within_days=60");
	}

	@Test
	void translatesEveryFieldOfTheFilterAndNeverSendsTheUnspecifiedLevelFlag() {
		this.replies.add(Reply.status(204));
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR, Level.MID), Set.of(Area.BACKEND, Area.FULLSTACK),
				Set.of(WorkMode.REMOTE, WorkMode.HYBRID), Set.of(ContractType.CLT, ContractType.PJ), "java spring");

		source().fetchLatest(filter);

		assertThat(this.received.get(0).rawQuery()).isEqualTo(
				"countries=pt,br&countries_only=true&sort=posted_at&order=desc&limit=100&offset=0&posted_within_days=60"
						+ "&seniority=junior,middle&category=backend,fullstack&work_mode=remote,hybrid"
						+ "&engagement=clt,pj&q=java%20spring");
		assertThat(this.received.get(0).rawQuery()).doesNotContain("seniority_include_unspecified");
	}

	@Test
	void everyLevelHasAValueOfTheApi() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(new JobFilter(Set.of(Level.values()), null, null, null, null));

		assertThat(this.received.get(0).rawQuery())
			.endsWith("&seniority=intern,junior,middle,senior,principal,lead,staff");
	}

	@Test
	void specialistIsSentAsPrincipalAndCoordinatorAsLeadWithoutRepeating() {
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.status(204));

		source().fetchLatest(new JobFilter(Set.of(Level.SPECIALIST), null, null, null, null));
		source().fetchLatest(new JobFilter(Set.of(Level.COORDINATOR, Level.TECH_LEAD), null, null, null, null));

		assertThat(this.received.get(0).rawQuery()).contains("&seniority=principal");
		assertThat(this.received.get(1).rawQuery()).contains("&seniority=lead").doesNotContain("lead,lead");
	}

	@Test
	void everyAreaThatHasACategoryIsSentAndTheOthersAreNot() {
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.status(204));

		source().fetchLatest(new JobFilter(null, Set.of(Area.values()), null, null, null));
		source().fetchLatest(new JobFilter(null, Set.of(Area.AI, Area.CX, Area.PRODUCT), null, null, null));

		assertThat(this.received.get(0).rawQuery())
			.contains("&category=qa,backend,frontend,fullstack,mobile,devops,data_engineering,security");
		assertThat(this.received.get(1).rawQuery()).doesNotContain("category");
	}

	@Test
	void everyWorkModeIsSent() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(new JobFilter(null, null, Set.of(WorkMode.values()), null, null));

		assertThat(this.received.get(0).rawQuery()).contains("&work_mode=remote,onsite,hybrid");
	}

	@Test
	void noPostedWithinDaysWhenTheAgeFilterIsZero() {
		this.replies.add(Reply.status(204));

		source(settings().age(0)).fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).rawQuery()).doesNotContain("posted_within_days");
	}

	@Test
	void blankAndRepeatedCountriesAreCleanedAndTheTermIsEncoded() {
		this.replies.add(Reply.status(204));

		source(settings().countries("pt", " ", "pt", " br "))
			.fetchLatest(new JobFilter(null, null, null, null, "c# & .net"));

		assertThat(this.received.get(0).rawQuery()).startsWith("countries=pt,br&").endsWith("&q=c%23%20%26%20.net");
	}

	@Test
	void sendsAGenericUserAgentWithoutPersonalDataAndNoKey() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).userAgent()).isEqualTo("search-job/0.1 (study project)").doesNotContain("@");
		assertThat(this.received.get(0).authorization()).isNull();
	}

	// ---- the answer and the pages

	@Test
	void parsesTheEnvelopeAndMapsTheJobIgnoringUnknownFields() {
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.totalInSource()).isEqualTo(90);
		assertThat(result.jobs()).hasSize(1);
		Job job = result.jobs().get(0);
		assertThat(job.getSource()).isEqualTo(Source.FREEHIRE);
		assertThat(job.getExternalId()).isEqualTo("dev-java-junior-ab12");
		assertThat(job.getTitle()).isEqualTo("Desenvolvedor Java Junior de Teste");
		assertThat(job.getPlatform()).isEqualTo("gupy");
		assertThat(job.getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(job.getArea()).isEqualTo(Area.BACKEND);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.getContractType()).isEqualTo(ContractType.CLT);
		assertThat(job.getCity()).isEqualTo("Porto");
		assertThat(job.isActive()).isTrue();
		assertThat(result.truncated()).isFalse();
		assertThat(result.warnings()).isEmpty();
	}

	@Test
	void anAnswerThatIsAPlainListIsAccepted() {
		this.replies.add(Reply.ok("[" + job("a") + "," + job("b") + "]"));

		JobSearchResult result = source(settings().pages(100, 3)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b");
		assertThat(result.totalInSource()).isEqualTo(2);
	}

	@Test
	void answerWithoutTheDataListOrWithAnEmptyOneMeansNoJobs() {
		this.replies.add(Reply.ok("{\"mensagem\": \"nada\"}"));
		this.replies.add(Reply.ok("{\"data\": [], \"meta\": {\"total\": 0}}"));
		this.replies.add(Reply.ok("{\"data\": \"x\"}"));
		this.replies.add(Reply.ok("   "));

		for (int i = 0; i < 4; i++) {
			assertThat(source().fetchLatest(JobFilter.empty()).jobs()).isEmpty();
		}
		assertThat(this.received).hasSize(4);
	}

	@Test
	void skipsItemsWithoutSlugOrTitleAndOddItemsAndStillCountsThemInTheTotal() {
		this.replies.add(Reply.ok("""
				{"data": [
				  {"title": "Sem slug"},
				  {"public_slug": "g2"},
				  null,
				  "texto",
				  {"public_slug": "g5", "title": "Vaga boa", "closed_at": "2026-12-01T00:00:00Z"}
				]}
				"""));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("g5");
		assertThat(result.jobs().get(0).isActive()).isFalse();
		assertThat(result.totalInSource()).isEqualTo(5);
	}

	@Test
	void readsTheNextPageWhileThePageIsFullAndStopsAtAShortOne() {
		this.replies.add(Reply.ok(page(null, null, "a", "b")));
		this.replies.add(Reply.ok(page(null, null, "c", "d")));
		this.replies.add(Reply.ok(page(null, null, "e")));

		JobSearchResult result = source(settings().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b", "c", "d", "e");
		assertThat(result.totalInSource()).isEqualTo(5);
		assertThat(result.truncated()).isFalse();
		assertThat(this.received).extracting(Received::rawQuery)
			.extracting((query) -> query.replaceAll(".*(limit=\\d+&offset=\\d+).*", "$1"))
			.containsExactly("limit=2&offset=0", "limit=2&offset=2", "limit=2&offset=4");
	}

	@Test
	void stopsWhenAllTheJobsTheApiReportsWereRead() {
		this.replies.add(Reply.ok(page(4, 2, "a", "b")));
		this.replies.add(Reply.ok(page(4, 2, "c", "d")));
		this.replies.add(Reply.ok(page(4, 2, "e", "f")));

		JobSearchResult result = source(settings().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(4);
		assertThat(result.totalInSource()).isEqualTo(4);
		assertThat(result.truncated()).isFalse();
	}

	@Test
	void stopsAtTheCeilingOfPagesAndIsTruncatedWhenThereIsMore() {
		this.replies.add(Reply.ok(page(100, 2, "a", "b")));
		this.replies.add(Reply.ok(page(100, 2, "c", "d")));
		this.replies.add(Reply.ok(page(100, 2, "e", "f")));

		JobSearchResult result = source(settings().pages(2, 2)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(4);
		assertThat(result.totalInSource()).isEqualTo(100);
		assertThat(result.truncated()).isTrue();
	}

	@Test
	void whenTheApiGivesFewerPerPageThanAskedItsLimitIsTheOneThatCountsAndTheOffsetFollowsWhatWasRead() {
		this.replies.add(Reply.ok(page(5, 2, "a", "b")));
		this.replies.add(Reply.ok(page(5, 2, "c", "d")));
		this.replies.add(Reply.ok(page(5, 2, "e")));

		JobSearchResult result = source(settings().pages(10, 10)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b", "c", "d", "e");
		assertThat(this.received).extracting(Received::rawQuery)
			.extracting((query) -> query.replaceAll(".*offset=(\\d+).*", "$1"))
			.containsExactly("0", "2", "4");
	}

	@Test
	void stopsOnAnEmptyPageOrA204() {
		this.replies.add(Reply.ok(page(null, null, "a", "b")));
		this.replies.add(Reply.status(204));

		JobSearchResult result = source(settings().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(2);
		assertThat(result.truncated()).isFalse();
	}

	@Test
	void doesNotAskBeyondTheWindowOfTenThousandAndIsTruncated() {
		List<String> items = IntStream.range(0, 6000).mapToObj((i) -> job("v" + i)).toList();
		this.replies.add(Reply.ok(envelope(items, 20000, 6000)));
		this.replies.add(Reply.ok(envelope(items, 20000, 6000)));

		JobSearchResult result = source(settings().pages(6000, 5)).fetchLatest(JobFilter.empty());

		// offset 6000 + limit 6000 would pass 10000
		assertThat(this.received).hasSize(1);
		assertThat(result.jobs()).hasSize(6000);
		assertThat(result.truncated()).isTrue();
	}

	@Test
	void sameJobTwiceInTheSearchIsReturnedOnce() {
		this.replies.add(Reply.ok(page(null, 2, "a", "b")));
		this.replies.add(Reply.ok(page(null, 2, "b", "c")));

		JobSearchResult result = source(settings().pages(2, 2)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b", "c");
	}

	// ---- failures

	@Test
	void keepsWhatWasReadWhenALaterPageFailsAndSaysItIsTruncated() {
		this.replies.add(Reply.ok(page(null, null, "a", "b")));
		this.replies.add(Reply.status(500));

		JobSearchResult result = source(settings().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("a", "b");
		assertThat(this.received).hasSize(2);
		assertThat(result.truncated()).isTrue();
		assertThat(result.warnings()).containsExactly("Freehire search stopped early, so some jobs may be missing");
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
		this.replies.add(Reply.status(400));
		this.replies.add(Reply.status(404));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).hasMessageContaining("400");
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
		FreehireJobSource source = source();
		this.server.stop(0);

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
	}

	@Test
	void disabledSourceThrowsWithoutAnyRequest() {
		FreehireJobSource source = source(settings().disabled());

		assertThat(source.enabled()).isFalse();
		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceDisabledException.class)
			.hasMessage("Freehire source is disabled");
		assertThat(this.received).isEmpty();
	}

	// ---- 429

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
	void a429WithABodyThatIsNotJsonIsRetriedWithoutReadingTheBody() {
		this.replies.add(new Reply(429, "<html><body>429 Too Many Requests</body></html>", Map.of()));
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source(settings().retries(3, Duration.ofSeconds(42), Duration.ofMinutes(2)))
			.fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(42));
	}

	@Test
	void retriesAfter429UsingTheBackoffWhenThereIsNoRetryAfterOrItIsUnreadable() {
		this.replies.add(Reply.status(429));
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "daqui a pouco")));
		this.replies.add(Reply.ok(ONE_JOB));

		source(settings().retries(3, Duration.ofSeconds(42), Duration.ofMinutes(2))).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(3);
		assertThat(this.sleeps).hasSize(2);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(42));
		assertAbout(this.sleeps.get(1), Duration.ofSeconds(42));
	}

	@Test
	void retryAfterAsHttpDateIsRelativeToTheClock() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "Wed, 16 Dec 2026 12:00:30 GMT")));
		this.replies.add(Reply.ok(ONE_JOB));

		source().fetchLatest(JobFilter.empty());

		assertAbout(this.sleeps.get(0), Duration.ofSeconds(30));
	}

	@Test
	void retryAfterInThePastOrNegativeMeansNoWait() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "Wed, 16 Dec 2026 11:00:00 GMT")));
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
		FreehireJobSource source = source(settings().retries(2, Duration.ofSeconds(1), Duration.ofMinutes(2)));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("429");

		assertThat(this.received).hasSize(3);
		assertThat(this.sleeps).hasSize(2);
	}

	@Test
	void doesNotRetryWhenMaxRetriesIsZero() {
		this.replies.add(Reply.status(429));
		FreehireJobSource source = source(settings().retries(0, Duration.ofSeconds(1), Duration.ofMinutes(2)));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);

		assertThat(this.received).hasSize(1);
	}

	@Test
	void retryAfterAboveTheCapThrowsWithoutWaitingOrRetrying() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "300")));
		this.replies.add(Reply.ok(ONE_JOB));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("Freehire rate limited, retry after 300 s");

		assertThat(this.received).hasSize(1);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void a429OnALaterPageKeepsWhatWasReadWhenTheWaitIsTooLong() {
		this.replies.add(Reply.ok(page(null, null, "a", "b")));
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "900")));

		JobSearchResult result = source(settings().pages(2, 10)).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(2);
		assertThat(result.truncated()).isTrue();
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void waitAfter429AlsoHoldsBackTheNextCall() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		this.replies.add(Reply.status(204));
		FreehireJobSource source = source(settings().retries(0, Duration.ofSeconds(30), Duration.ofMinutes(2)));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
		assertThat(this.sleeps).isEmpty();

		source.fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(7));
	}

	@Test
	void waitsTheMinimumIntervalBetweenRequests() {
		this.replies.add(Reply.ok(page(null, 2, "a", "b")));
		this.replies.add(Reply.status(204));

		source(settings().pages(2, 5).interval(Duration.ofHours(1))).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).hasSize(1);
		assertThat(this.sleeps.get(0)).isGreaterThan(Duration.ofMinutes(59)).isLessThanOrEqualTo(Duration.ofHours(1));
	}

	@Test
	void interruptionWhileWaitingThrowsAndKeepsTheThreadInterrupted() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		FreehireJobSource source = new FreehireJobSource(settings().properties(), CLOCK, JsonMapper.builder().build(),
				() -> List.of(), (duration) -> {
					throw new InterruptedException("test");
				});

		try {
			assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
			assertThat(Thread.currentThread().isInterrupted()).isTrue();
		}
		finally {
			Thread.interrupted(); // clears the flag so it does not leak into other tests
		}
	}

	// ---- identity of the source

	@Test
	void sourceIsFreehireAndItDoesNotDoDetailsNorOpenChecksYet() {
		FreehireJobSource source = source();

		assertThat(source.source()).isEqualTo(Source.FREEHIRE);
		assertThat(source.pageSize()).isEqualTo(100);
		assertThat(source.supportsDetails()).isFalse();
		assertThat(source.supportsOpenCheck()).isFalse();
		assertThat(source.disabledHint()).contains("SYNC_FREEHIRE_ENABLED");
	}

	// ---- technologies: only the ones that already exist in the table

	private static String jobWithSkills(String slug, String skills) {
		return "{\"public_slug\": \"" + slug + "\", \"title\": \"Vaga\", \"skills\": " + skills + "}";
	}

	@Test
	void linksOnlySkillsThatExistInTheTableWithTheNameOfTheTable() {
		this.replies
			.add(Reply.ok("{\"data\": [" + jobWithSkills("a", "[\"java\", \"sql-server\", \"ci-cd\", \"agile\"]") + ","
					+ jobWithSkills("b", "[\"agile\", \"user-stories\"]") + "," + job("c") + "]}"));

		JobSearchResult result = source(settings(), () -> List.of("Java", "SQL Server", "CI/CD", "Docker"))
			.fetchLatest(JobFilter.empty());

		assertThat(result.technologies()).containsOnlyKeys("a");
		assertThat(result.technologies().get("a")).containsExactly("Java", "SQL Server", "CI/CD");
		assertThat(result.technologiesOf(result.jobs().get(1))).isEmpty();
	}

	@Test
	void theTableIsReadOnceAndOnlyWhenSomeJobHasSkills() {
		AtomicInteger reads = new AtomicInteger();
		Supplier<List<String>> names = () -> {
			reads.incrementAndGet();
			return List.of("Java");
		};
		this.replies.add(Reply.ok(page(null, null, "a", "b")));
		this.replies.add(Reply
			.ok("{\"data\": [" + jobWithSkills("a", "[\"java\"]") + "," + jobWithSkills("b", "[\"java\"]") + "]}"));

		source(settings(), names).fetchLatest(JobFilter.empty());
		assertThat(reads).hasValue(0);

		source(settings(), names).fetchLatest(JobFilter.empty());
		assertThat(reads).hasValue(1);
	}

	@Test
	void ifTheTableCannotBeReadTheJobsStillComeWithoutTechnologies() {
		this.replies.add(Reply.ok("{\"data\": [" + jobWithSkills("a", "[\"java\"]") + "]}"));

		JobSearchResult result = source(settings(), () -> {
			throw new IllegalStateException("banco indisponivel");
		}).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(result.technologies()).isEmpty();
	}

	// ---- normalize (the same request must share one search)

	@Test
	void normalizeJoinsCoordinatorWithTechLeadAndDropsAreasWithoutACategory() {
		JobFilter filter = new JobFilter(Set.of(Level.COORDINATOR, Level.JUNIOR), Set.of(Area.AI, Area.DATA, Area.CX),
				Set.of(WorkMode.REMOTE), Set.of(ContractType.PJ), " Spring ");

		JobFilter normalized = source().normalize(filter);

		assertThat(normalized).isEqualTo(new JobFilter(Set.of(Level.JUNIOR, Level.TECH_LEAD), Set.of(Area.DATA),
				Set.of(WorkMode.REMOTE), Set.of(ContractType.PJ), "Spring"));
	}

	@Test
	void normalizeKeepsWhatTheSourceReadsAndIsIdempotent() {
		FreehireJobSource source = source();
		JobFilter filter = new JobFilter(Set.of(Level.values()), Set.of(Area.values()), Set.of(WorkMode.values()),
				Set.of(ContractType.values()), "java");

		JobFilter normalized = source.normalize(filter);

		assertThat(normalized.levels()).doesNotContain(Level.COORDINATOR).contains(Level.TECH_LEAD, Level.SPECIALIST);
		assertThat(normalized.areas()).doesNotContain(Area.AI, Area.CX, Area.PRODUCT).hasSize(8);
		assertThat(normalized.workModes()).containsExactlyInAnyOrder(WorkMode.values());
		assertThat(normalized.contractTypes()).containsExactlyInAnyOrder(ContractType.values());
		assertThat(normalized.searchTerm()).isEqualTo("java");
		assertThat(source.normalize(normalized)).isEqualTo(normalized);
		assertThat(source.normalize(JobFilter.empty())).isEqualTo(JobFilter.empty());
	}

	@Test
	void filtersThatGiveTheSameRequestGetTheSameSearchKeyAndTheSameAddress() {
		FreehireJobSource source = source();
		JobFilter withCoordinator = new JobFilter(Set.of(Level.COORDINATOR), Set.of(Area.BACKEND, Area.AI), null, null,
				null);
		JobFilter withLead = new JobFilter(Set.of(Level.TECH_LEAD), Set.of(Area.BACKEND), null, null, null);

		assertThat(SearchKeys.of(Source.FREEHIRE, source.normalize(withCoordinator)))
			.isEqualTo(SearchKeys.of(Source.FREEHIRE, source.normalize(withLead)));
		assertThat(source.buildUri(source.normalize(withCoordinator), 0)).isEqualTo(source.buildUri(withLead, 0));
	}

}
