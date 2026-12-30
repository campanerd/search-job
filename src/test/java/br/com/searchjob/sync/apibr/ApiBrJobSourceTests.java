package br.com.searchjob.sync.apibr;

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
import java.time.LocalDateTime;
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
 * here ever reaches the real API BR.
 */
@Timeout(30)
class ApiBrJobSourceTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC);

	private static final String ONE_ISSUE = """
			[
			  {
			    "title": "Desenvolvedor Java Junior de Teste",
			    "url": "https://github.com/exemplo-org/vagas-exemplo/issues/1",
			    "created_at": "2026-12-01T10:30:00Z",
			    "updated_at": "2026-12-02T10:30:00Z",
			    "comments": 0,
			    "user": { "login": "pessoa-ficticia" },
			    "labels": [
			      { "name": "Java", "type": "label", "color": "ffffff" },
			      { "name": "Júnior", "type": "label", "color": "ffffff" },
			      { "name": "Remoto", "type": "label", "color": "ffffff" },
			      { "name": "CLT", "type": "label", "color": "ffffff" },
			      { "name": "Stale", "type": "label", "color": "ffffff" },
			      { "name": "algo", "type": "topic", "color": "ffffff" }
			    ],
			    "repository": { "full_name": "exemplo-org/vagas-exemplo" },
			    "campo_que_nao_existia": { "a": 1 }
			  }
			]
			""";

	private HttpServer server;

	private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();

	private final List<Received> received = new CopyOnWriteArrayList<>();

	private final List<Duration> sleeps = new ArrayList<>();

	private final List<ApiBrJobSource> clients = new ArrayList<>();

	@BeforeEach
	void startServer() throws IOException {
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.server.createContext("/", this::handle);
		this.server.start();
	}

	/** Every client of a test is closed at the end of it. */
	private ApiBrJobSource closedAfterTheTest(ApiBrJobSource client) {
		this.clients.add(client);
		return client;
	}

	@AfterEach
	void stopServer() {
		this.clients.forEach(ApiBrJobSource::close);
		this.server.stop(0);
	}

	private record Reply(int status, String body, Map<String, String> headers) {

		static Reply ok(String body) {
			return new Reply(200, body, Map.of());
		}

		static Reply ok(String body, String totalResults, String totalPages) {
			return new Reply(200, body, Map.of("X-total-results", totalResults, "X-total-pages", totalPages));
		}

		static Reply status(int status) {
			return new Reply(status, "", Map.of());
		}

	}

	private record Received(String method, String path, String rawQuery, String userAgent) {

	}

	private void handle(HttpExchange exchange) throws IOException {
		this.received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
				exchange.getRequestURI().getRawQuery(), exchange.getRequestHeaders().getFirst("User-Agent")));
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
		return "http://127.0.0.1:" + this.server.getAddress().getPort() + "/vagas/api/v2";
	}

	private ApiBrProperties properties(boolean enabled, int perPage, int maxPages, Duration minInterval, int maxRetries,
			Duration backoff, Duration maxRetryWait, List<String> repositories, List<String> excluded) {
		return new ApiBrProperties(baseUrl(), enabled, "pt", perPage, maxPages, minInterval, maxRetries, backoff,
				maxRetryWait, Duration.ofSeconds(5), repositories, excluded);
	}

	private ApiBrJobSource source(ApiBrProperties properties) {
		return closedAfterTheTest(
				new ApiBrJobSource(properties, CLOCK, JsonMapper.builder().build(), this.sleeps::add));
	}

	private ApiBrJobSource source() {
		return source(properties(true, 100, 10, Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2),
				List.of(), List.of()));
	}

	private ApiBrJobSource source(int perPage, int maxPages) {
		return source(properties(true, perPage, maxPages, Duration.ZERO, 3, Duration.ofSeconds(30),
				Duration.ofMinutes(2), List.of(), List.of()));
	}

	private ApiBrJobSource source(Duration minInterval, int maxRetries, Duration backoff, Duration maxRetryWait) {
		return source(properties(true, 100, 10, minInterval, maxRetries, backoff, maxRetryWait, List.of(), List.of()));
	}

	private ApiBrJobSource source(List<String> repositories, List<String> excluded) {
		return source(properties(true, 100, 10, Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2),
				repositories, excluded));
	}

	/** The wait is counted from the 429, so it is a little less than the asked time. */
	private static void assertAbout(Duration actual, Duration expected) {
		assertThat(actual).isBetween(expected.minusSeconds(2), expected);
	}

	/** An issue with an invented title and link, in the repository of the given name. */
	private static String issue(int number, String repository, String labelName) {
		return """
				{"title": "Vaga %d", "url": "https://github.com/%s/issues/%d", "created_at": "2026-12-01T10:30:00Z",
				 "labels": [{"name": "%s", "type": "label"}], "repository": {"full_name": "%s"}}
				""".formatted(number, repository, number, labelName, repository);
	}

	private static String page(String... issues) {
		return "[" + String.join(",", issues) + "]";
	}

	@Test
	void asksForTheIssuesPathWithLangPerPageAndPageOne() {
		this.replies.add(Reply.ok("[]"));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(1);
		assertThat(this.received.get(0).method()).isEqualTo("GET");
		assertThat(this.received.get(0).path()).isEqualTo("/vagas/api/v2/issues");
		assertThat(this.received.get(0).rawQuery()).isEqualTo("lang=pt&per_page=100&page=1");
	}

	@Test
	void baseUrlWithTrailingSlashStillWorks() {
		this.replies.add(Reply.ok("[]"));
		ApiBrProperties properties = new ApiBrProperties(baseUrl() + "/", true, "pt", 100, 10, Duration.ZERO, 0,
				Duration.ZERO, Duration.ZERO, Duration.ofSeconds(5), List.of(), List.of());

		source(properties).fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).path()).isEqualTo("/vagas/api/v2/issues");
	}

	@Test
	void blankLangIsNotSent() {
		this.replies.add(Reply.ok("[]"));
		ApiBrProperties properties = new ApiBrProperties(baseUrl(), true, " ", 50, 10, Duration.ZERO, 0, Duration.ZERO,
				Duration.ZERO, Duration.ofSeconds(5), null, null);

		source(properties).fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).rawQuery()).isEqualTo("per_page=50&page=1");
	}

	@Test
	void technologiesInTheSearchTermGoAsLabelsJoinedByComma() {
		this.replies.add(Reply.ok("[]"));

		source().fetchLatest(new JobFilter(null, null, null, null, "java, Python"));

		assertThat(this.received.get(0).rawQuery()).isEqualTo("lang=pt&per_page=100&page=1&labels=Java,Python");
	}

	@Test
	void technologiesSeparatedBySpacesAreFoundAndAliasesUseTheLabelName() {
		this.replies.add(Reply.ok("[]"));

		source().fetchLatest(new JobFilter(null, null, null, null, "nodejs postgres"));

		assertThat(this.received.get(0).rawQuery()).endsWith("&labels=Node.js,PostgreSQL");
	}

	@Test
	void aTechnologyWithSpacesIsEncodedWithPercent20() {
		this.replies.add(Reply.ok("[]"));

		source().fetchLatest(new JobFilter(null, null, null, null, "Testes Automatizados"));

		assertThat(this.received.get(0).rawQuery()).endsWith("&labels=Testes%20Automatizados");
	}

	@Test
	void wordsThatAreNotTechnologiesAreNotSentAndWithNoneThereIsNoLabelsParameter() {
		this.replies.add(Reply.ok("[]"));
		this.replies.add(Reply.ok("[]"));

		source().fetchLatest(new JobFilter(null, null, null, null, "spring"));
		source().fetchLatest(new JobFilter(null, null, null, null, "spring java"));

		assertThat(this.received.get(0).rawQuery()).doesNotContain("labels");
		assertThat(this.received.get(1).rawQuery()).endsWith("&labels=Java");
	}

	@Test
	void levelsAreasWorkModesAndContractsAreNotSentBecauseTheApiOnlyFiltersByLabel() {
		this.replies.add(Reply.ok("[]"));
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR), Set.of(Area.BACKEND), Set.of(WorkMode.REMOTE),
				Set.of(ContractType.CLT), null);

		source().fetchLatest(filter);

		assertThat(this.received.get(0).rawQuery()).isEqualTo("lang=pt&per_page=100&page=1");
	}

	@Test
	void sendsAGenericUserAgentWithoutPersonalData() {
		this.replies.add(Reply.ok("[]"));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).userAgent()).isEqualTo("search-job/0.1 (study project)").doesNotContain("@");
	}

	@Test
	void parsesTheListAndMapsTheJobsIgnoringUnknownFields() {
		this.replies.add(Reply.ok(ONE_ISSUE, "1", "1"));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.totalInSource()).isEqualTo(1);
		assertThat(result.jobs()).hasSize(1);
		Job job = result.jobs().get(0);
		assertThat(job.getSource()).isEqualTo(Source.API_BR);
		assertThat(job.getExternalId()).isEqualTo("exemplo-org/vagas-exemplo#1");
		assertThat(job.getTitle()).isEqualTo("Desenvolvedor Java Junior de Teste");
		assertThat(job.getUrl()).isEqualTo("https://github.com/exemplo-org/vagas-exemplo/issues/1");
		assertThat(job.getPlatform()).isEqualTo("exemplo-org/vagas-exemplo");
		assertThat(job.getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(job.getContractType()).isEqualTo(ContractType.CLT);
		assertThat(job.getDescription()).isNull();
		assertThat(job.getCompany()).isNull();
		assertThat(job.isActive()).isTrue();
		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 30));
		assertThat(job.getSyncedAt()).isEqualTo(LocalDateTime.of(2026, 12, 10, 12, 0));
	}

	@Test
	void technologiesFromTheLabelsComeBackByExternalId() {
		this.replies.add(Reply
			.ok(page(issue(1, "org/repo", "Java"), issue(2, "org/repo", "Remoto"), issue(3, "org/repo", "Docker"))));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(3);
		assertThat(result.technologiesOf(result.jobs().get(0))).containsExactly("Java");
		// no technology label: unknown, so no entry at all
		assertThat(result.technologies()).doesNotContainKey("org/repo#2");
		assertThat(result.technologiesOf(result.jobs().get(1))).isEmpty();
		assertThat(result.technologiesOf(result.jobs().get(2))).containsExactly("Docker");
	}

	@Test
	void theTotalWithoutHeadersIsTheNumberOfIssuesRead() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java"), "{\"title\": \"sem link\"}")));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(result.totalInSource()).isEqualTo(2);
	}

	@Test
	void readsEveryPageTheHeadersAnnounceAndUsesTheTotalHeader() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java"), issue(2, "org/repo", "Java")), "5", "3"));
		this.replies.add(Reply.ok(page(issue(3, "org/repo", "Java"), issue(4, "org/repo", "Java")), "5", "3"));
		this.replies.add(Reply.ok(page(issue(5, "org/repo", "Java")), "5", "3"));

		JobSearchResult result = source(2, 10).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(3);
		assertThat(this.received).extracting(Received::rawQuery)
			.containsExactly("lang=pt&per_page=2&page=1", "lang=pt&per_page=2&page=2", "lang=pt&per_page=2&page=3");
		assertThat(result.jobs()).hasSize(5);
		assertThat(result.totalInSource()).isEqualTo(5);
	}

	@Test
	void stopsAtMaxPagesEvenWhenTheHeadersAnnounceMore() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java")), "50", "50"));
		this.replies.add(Reply.ok(page(issue(2, "org/repo", "Java")), "50", "50"));
		this.replies.add(Reply.ok(page(issue(3, "org/repo", "Java")), "50", "50"));

		JobSearchResult result = source(1, 2).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).hasSize(2);
		assertThat(result.totalInSource()).isEqualTo(50);
	}

	@Test
	void stopsAfterTheLastPageAnnouncedByTheHeaders() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java")), "1", "1"));
		this.replies.add(Reply.ok(page(issue(2, "org/repo", "Java")), "1", "1"));

		source(1, 10).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(1);
	}

	@Test
	void withoutHeadersItKeepsGoingWhilePagesAreFullAndStopsAtAShortPage() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java"), issue(2, "org/repo", "Java"))));
		this.replies.add(Reply.ok(page(issue(3, "org/repo", "Java"), issue(4, "org/repo", "Java"))));
		this.replies.add(Reply.ok(page(issue(5, "org/repo", "Java"))));
		this.replies.add(Reply.ok(page(issue(6, "org/repo", "Java"))));

		JobSearchResult result = source(2, 10).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(3);
		assertThat(result.jobs()).hasSize(5);
		assertThat(result.totalInSource()).isEqualTo(5);
	}

	@Test
	void unreadableHeadersAreTreatedAsMissing() {
		this.replies.add(new Reply(200, page(issue(1, "org/repo", "Java")),
				Map.of("X-total-results", "muitas", "X-total-pages", "varias")));

		JobSearchResult result = source(2, 10).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(1);
		assertThat(result.totalInSource()).isEqualTo(1);
	}

	@Test
	void sameIssueOnTwoPagesIsKeptOnce() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java"), issue(2, "org/repo", "Java")), "3", "2"));
		this.replies.add(Reply.ok(page(issue(2, "org/repo", "Java"), issue(3, "org/repo", "Java")), "3", "2"));

		JobSearchResult result = source(2, 10).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId)
			.containsExactly("org/repo#1", "org/repo#2", "org/repo#3");
	}

	@Test
	void emptyListAndStatus204AndEmptyBodyMeanNoJobs() {
		this.replies.add(Reply.ok("[]"));
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.ok("   "));

		for (int i = 0; i < 3; i++) {
			JobSearchResult result = source().fetchLatest(JobFilter.empty());
			assertThat(result.jobs()).isEmpty();
			assertThat(result.totalInSource()).isZero();
		}
	}

	@Test
	void anObjectHoldingTheArrayIsAccepted() {
		this.replies.add(Reply.ok("{\"issues\": " + page(issue(1, "org/repo", "Java")) + ", \"total\": 1}"));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
	}

	@Test
	void skipsIncompleteItemsAndKeepsTheGoodOnes() {
		this.replies.add(Reply.ok("""
				[null, 5, "texto", {"title": "Sem link"}, {"url": "https://exemplo.test/2"},
				 {"title": "Vaga boa", "url": "https://exemplo.test/3"}]
				"""));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getTitle).containsExactly("Vaga boa");
	}

	@Test
	void brokenLinkLabelBecomesAnInactiveJob() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Link-quebrado"))));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs().get(0).isActive()).isFalse();
	}

	@Test
	void theAuthorOfTheIssueIsNotCopiedToTheJob() {
		this.replies.add(Reply.ok(ONE_ISSUE));

		Job job = source().fetchLatest(JobFilter.empty()).jobs().get(0);

		assertThat(job.getTitle()).doesNotContain("pessoa-ficticia");
		assertThat(job.getUrl()).doesNotContain("pessoa-ficticia");
		assertThat(job.getPlatform()).doesNotContain("pessoa-ficticia");
	}

	@Test
	void keepsOnlyTheListedRepositoriesIgnoringCaseAndTotalsWhatWasKept() {
		this.replies.add(Reply.ok(
				page(issue(1, "org-a/vagas", "Java"), issue(2, "org-b/vagas", "Java"), issue(3, "ORG-A/Vagas", "Java")),
				"300", "1"));

		JobSearchResult result = source(List.of("org-a/vagas"), List.of()).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getTitle).containsExactly("Vaga 1", "Vaga 3");
		assertThat(result.totalInSource()).isEqualTo(2);
	}

	@Test
	void dropsTheExcludedRepositoriesAndTotalsWhatWasKept() {
		this.replies.add(Reply.ok(page(issue(1, "org-a/vagas", "Java"), issue(2, "org-b/vagas", "Java")), "300", "1"));

		JobSearchResult result = source(List.of(), List.of("org-b/vagas")).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getTitle).containsExactly("Vaga 1");
		assertThat(result.totalInSource()).isEqualTo(1);
	}

	@Test
	void anIssueWithoutRepositoryIsDroppedWhenThereIsAnIncludeListButKeptWithAnExcludeList() {
		String noRepository = "{\"title\": \"Sem repo\", \"url\": \"https://exemplo.test/9\"}";
		this.replies.add(Reply.ok(page(noRepository)));
		this.replies.add(Reply.ok(page(noRepository)));

		assertThat(source(List.of("org-a/vagas"), List.of()).fetchLatest(JobFilter.empty()).jobs()).isEmpty();
		assertThat(source(List.of(), List.of("org-b/vagas")).fetchLatest(JobFilter.empty()).jobs()).hasSize(1);
	}

	@Test
	void pagingCountsEveryIssueOfThePageNotOnlyTheKeptOnes() {
		// a full page (2 of 2) where nothing is kept must still lead to the next page
		this.replies.add(Reply.ok(page(issue(1, "org-b/vagas", "Java"), issue(2, "org-b/vagas", "Java"))));
		this.replies.add(Reply.ok(page(issue(3, "org-a/vagas", "Java"))));
		ApiBrProperties properties = properties(true, 2, 10, Duration.ZERO, 3, Duration.ofSeconds(30),
				Duration.ofMinutes(2), List.of("org-a/vagas"), List.of());

		JobSearchResult result = source(properties).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(result.jobs()).extracting(Job::getTitle).containsExactly("Vaga 3");
	}

	@Test
	void propertiesKeepPageSizeAndLimitsInTheAllowedRange() {
		ApiBrProperties properties = new ApiBrProperties("http://x", false, "pt", 5000, 0, Duration.ZERO, 0,
				Duration.ZERO, Duration.ZERO, Duration.ofSeconds(1), null, null);

		assertThat(properties.perPage()).isEqualTo(100);
		assertThat(properties.maxPages()).isEqualTo(1);
		assertThat(properties.repositories()).isEmpty();
		assertThat(properties.excludeRepositories()).isEmpty();
		assertThat(new ApiBrProperties("http://x", false, "pt", 0, 1, Duration.ZERO, 0, Duration.ZERO, Duration.ZERO,
				Duration.ofSeconds(1), null, null)
			.perPage()).isEqualTo(1);
	}

	@Test
	void retriesAfter429UsingTheRetryAfterHeader() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		this.replies.add(Reply.ok(ONE_ISSUE, "1", "1"));

		JobSearchResult result = source(Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2))
			.fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(7));
		assertThat(result.jobs()).hasSize(1);
	}

	@Test
	void retriesAfter429UsingTheBackoffWhenThereIsNoRetryAfter() {
		this.replies.add(Reply.status(429));
		this.replies.add(Reply.ok("[]"));

		source(Duration.ZERO, 3, Duration.ofSeconds(42), Duration.ofMinutes(2)).fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(42));
	}

	@Test
	void retryAfterAsHttpDateIsRelativeToTheClock() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "Thu, 10 Dec 2026 12:00:30 GMT")));
		this.replies.add(Reply.ok("[]"));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(30));
	}

	@Test
	void unreadableRetryAfterFallsBackToTheBackoff() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "daqui a pouco")));
		this.replies.add(Reply.ok("[]"));

		source(Duration.ZERO, 3, Duration.ofSeconds(42), Duration.ofMinutes(2)).fetchLatest(JobFilter.empty());

		assertAbout(this.sleeps.get(0), Duration.ofSeconds(42));
	}

	@Test
	void persistent429ThrowsAfterTheConfiguredRetries() {
		for (int i = 0; i < 5; i++) {
			this.replies.add(Reply.status(429));
		}
		ApiBrJobSource source = source(Duration.ZERO, 2, Duration.ofSeconds(1), Duration.ofMinutes(2));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("429");

		assertThat(this.received).hasSize(3);
		assertThat(this.sleeps).hasSize(2);
	}

	@Test
	void doesNotRetryWhenMaxRetriesIsZero() {
		this.replies.add(Reply.status(429));
		ApiBrJobSource source = source(Duration.ZERO, 0, Duration.ofSeconds(1), Duration.ofMinutes(2));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);

		assertThat(this.received).hasSize(1);
	}

	@Test
	void retryAfterAboveTheCapThrowsWithoutWaitingOrRetrying() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "300")));
		this.replies.add(Reply.ok("[]"));
		ApiBrJobSource source = source(Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("API BR rate limited, retry after 300 s");

		assertThat(this.received).hasSize(1);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void a429OnALaterPageIsRetriedAndTheReadContinues() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java")), "2", "2"));
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "5")));
		this.replies.add(Reply.ok(page(issue(2, "org/repo", "Java")), "2", "2"));

		JobSearchResult result = source(1, 10).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(2);
		assertThat(this.received).extracting(Received::rawQuery)
			.containsExactly("lang=pt&per_page=1&page=1", "lang=pt&per_page=1&page=2", "lang=pt&per_page=1&page=2");
	}

	@Test
	void anErrorOnALaterPageFailsTheWholeRead() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java")), "2", "2"));
		this.replies.add(Reply.status(500));

		assertThatThrownBy(() -> source(1, 10).fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("500");
	}

	@Test
	void serverErrorThrowsWithoutRetrying() {
		this.replies.add(Reply.status(500));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("500");

		assertThat(this.received).hasSize(1);
	}

	@Test
	void clientErrorThrows() {
		this.replies.add(Reply.status(404));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("404");
	}

	@Test
	void malformedJsonThrows() {
		this.replies.add(Reply.ok("[ {\"title\": "));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("unreadable");
	}

	@Test
	void notJsonAtAllThrows() {
		this.replies.add(Reply.ok("isto nao e json"));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
	}

	@Test
	void jsonThatIsNeitherAnArrayNorAnObjectWithAnArrayThrows() {
		this.replies.add(Reply.ok("{\"mensagem\": \"formato novo\"}"));
		this.replies.add(Reply.ok("42"));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("unexpected format");
		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
	}

	@Test
	void unreachableServerThrows() {
		ApiBrJobSource source = source();
		this.server.stop(0);

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
	}

	@Test
	void waitsTheMinimumIntervalBetweenRequests() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java")), "2", "2"));
		this.replies.add(Reply.ok(page(issue(2, "org/repo", "Java")), "2", "2"));
		ApiBrJobSource source = source(properties(true, 1, 10, Duration.ofHours(1), 3, Duration.ofSeconds(30),
				Duration.ofMinutes(2), List.of(), List.of()));

		source.fetchLatest(JobFilter.empty());

		// two requests in one call: the second one waited
		assertThat(this.sleeps).hasSize(1);
		assertThat(this.sleeps.get(0)).isGreaterThan(Duration.ofMinutes(59)).isLessThanOrEqualTo(Duration.ofHours(1));
	}

	@Test
	void noWaitWhenTheMinimumIntervalIsZero() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java")), "2", "2"));
		this.replies.add(Reply.ok(page(issue(2, "org/repo", "Java")), "2", "2"));

		source(1, 10).fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void disabledSourceThrowsWithoutAnyRequest() {
		ApiBrJobSource source = source(properties(false, 100, 10, Duration.ZERO, 3, Duration.ofSeconds(30),
				Duration.ofMinutes(2), List.of(), List.of()));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("API BR source is disabled");

		assertThat(this.received).isEmpty();
	}

	@Test
	void interruptionWhileWaitingThrowsAndKeepsTheThreadInterrupted() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		ApiBrJobSource source = closedAfterTheTest(new ApiBrJobSource(properties(true, 100, 10, Duration.ZERO, 3,
				Duration.ofSeconds(30), Duration.ofMinutes(2), List.of(), List.of()), CLOCK,
				JsonMapper.builder().build(), (duration) -> {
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
	void sourceIsApiBr() {
		assertThat(source().source()).isEqualTo(Source.API_BR);
	}

	// ---- truncated (overflow)

	@Test
	void readingThatEndsOnTheLastPageOrAShortPageIsNotTruncated() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java"), issue(2, "org/repo", "Java")), "3", "2"));
		this.replies.add(Reply.ok(page(issue(3, "org/repo", "Java")), "3", "2"));

		assertThat(source(2, 10).fetchLatest(JobFilter.empty()).truncated()).isFalse();

		this.replies.add(Reply.ok(page(issue(4, "org/repo", "Java"))));
		assertThat(source(2, 10).fetchLatest(JobFilter.empty()).truncated()).isFalse();
	}

	@Test
	void stoppingAtMaxPagesWhileTheHeadersAnnounceMoreIsTruncated() {
		this.replies.add(Reply.ok(page(issue(1, "org/repo", "Java")), "50", "50"));
		this.replies.add(Reply.ok(page(issue(2, "org/repo", "Java")), "50", "50"));

		JobSearchResult result = source(1, 2).fetchLatest(JobFilter.empty());

		assertThat(result.truncated()).isTrue();
	}

	// ---- normalize (the same request must share one search)

	@Test
	void normalizeReducesTheFilterToTheTechnologiesTheApiReceives() {
		JobFilter filter = new JobFilter(Set.of(Level.JUNIOR), Set.of(Area.BACKEND), Set.of(WorkMode.REMOTE),
				Set.of(ContractType.CLT), "python, java");

		JobFilter normalized = source().normalize(filter);

		assertThat(normalized).isEqualTo(new JobFilter(null, null, null, null, "Java,Python"));
		assertThat(source().normalize(normalized)).isEqualTo(normalized);
		// The same labels are sent to the API before and after normalizing (the API reads
		// them as "or", so only the order changes)
		assertThat(source().labelsOf(normalized).split(","))
			.containsExactlyInAnyOrder(source().labelsOf(filter).split(","));
	}

	@Test
	void termsOutsideTheTechnologyTableAllBecomeTheSameSearchOfTheWholeCatalog() {
		ApiBrJobSource source = source();
		JobFilter spring = new JobFilter(null, null, null, null, "Spring Boot");
		JobFilter backend = new JobFilter(Set.of(Level.JUNIOR), null, null, null, "backend");
		JobFilter none = JobFilter.empty();

		assertThat(source.normalize(spring)).isEqualTo(JobFilter.empty());
		assertThat(SearchKeys.of(Source.API_BR, source.normalize(spring)))
			.isEqualTo(SearchKeys.of(Source.API_BR, source.normalize(backend)))
			.isEqualTo(SearchKeys.of(Source.API_BR, source.normalize(none)));
	}

	@Test
	void sameTechnologiesInAnyOrderOrAliasGiveTheSameSearchKey() {
		ApiBrJobSource source = source();

		assertThat(SearchKeys.of(Source.API_BR, source.normalize(new JobFilter(null, null, null, null, "golang; JS"))))
			.isEqualTo(SearchKeys.of(Source.API_BR,
					source.normalize(new JobFilter(Set.of(Level.SENIOR), null, null, null, "javascript go"))));
	}

	private ApiBrJobSource sourceWithTable(java.util.function.Supplier<List<String>> names) {
		return closedAfterTheTest(new ApiBrJobSource(properties(true, 100, 10, Duration.ZERO, 3, Duration.ofSeconds(30),
				Duration.ofMinutes(2), List.of(), List.of()), CLOCK, JsonMapper.builder().build(), this.sleeps::add,
				names));
	}

	@Test
	void anUnknownLabelBecomesATechnologyOnlyWhenTheTableHasIt() {
		this.replies.add(Reply.ok(page(issue(1, "exemplo-org/vagas-exemplo", "Tecnologia-Exemplo"),
				issue(2, "exemplo-org/vagas-exemplo", "Outra Coisa"))));

		JobSearchResult withName = sourceWithTable(() -> List.of("Tecnologia Exemplo")).fetchLatest(JobFilter.empty());

		assertThat(withName.technologies()).containsOnlyKeys("exemplo-org/vagas-exemplo#1");
		assertThat(withName.technologies().get("exemplo-org/vagas-exemplo#1")).containsExactly("Tecnologia Exemplo");
	}

	@Test
	void withAnEmptyTableAnUnknownLabelGivesNoTechnology() {
		this.replies.add(Reply.ok(page(issue(1, "exemplo-org/vagas-exemplo", "Tecnologia-Exemplo"))));

		JobSearchResult result = sourceWithTable(List::of).fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(result.technologies()).isEmpty();
	}

	@Test
	void theTableIsReadAgainAtEachSearch() {
		this.replies.add(Reply.ok(page(issue(1, "exemplo-org/vagas-exemplo", "Tecnologia-Exemplo"))));
		this.replies.add(Reply.ok(page(issue(1, "exemplo-org/vagas-exemplo", "Tecnologia-Exemplo"))));
		List<String> names = new ArrayList<>();
		ApiBrJobSource source = sourceWithTable(() -> List.copyOf(names));

		JobSearchResult before = source.fetchLatest(JobFilter.empty());
		names.add("Tecnologia Exemplo");
		JobSearchResult after = source.fetchLatest(JobFilter.empty());

		assertThat(before.technologies()).isEmpty();
		assertThat(after.technologies()).hasSize(1);
	}

	@Test
	void labelsWithoutTranslationAreLoggedAtInfoWithTheirCountsAndNotAsWarnings() {
		this.replies.add(Reply.ok(page(issue(1, "exemplo-org/vagas-exemplo", "Zeta Solta"),
				issue(2, "exemplo-org/vagas-exemplo", "Alfa Solta"),
				issue(3, "exemplo-org/vagas-exemplo", "Zeta Solta"),
				issue(4, "exemplo-org/vagas-exemplo", "Alfa Solta"),
				issue(5, "exemplo-org/vagas-exemplo", "Beta Solta"), issue(6, "exemplo-org/vagas-exemplo", "Kotlin"))));
		ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
			.getLogger(ApiBrJobSource.class);
		ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender = new ch.qos.logback.core.read.ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		JobSearchResult result;
		try {
			result = sourceWithTable(List::of).fetchLatest(JobFilter.empty());
		}
		finally {
			logger.detachAppender(appender);
		}

		assertThat(result.warnings()).isEmpty();
		assertThat(appender.list).filteredOn((event) -> event.getLevel() == ch.qos.logback.classic.Level.INFO)
			.extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
			.containsExactly(
					"API BR labels without a translation: 3 different, most frequent: alfa solta=2, zeta solta=2, beta solta=1");
	}

}
