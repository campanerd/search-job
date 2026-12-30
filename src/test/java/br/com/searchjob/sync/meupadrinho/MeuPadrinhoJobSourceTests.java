package br.com.searchjob.sync.meupadrinho;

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
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
 * here ever reaches the real Meu Padrinho.
 */
@Timeout(30)
class MeuPadrinhoJobSourceTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

	private static final String ONE_JOB = """
			{
			  "vagas": [
			    {
			      "titulo_vaga": "Desenvolvedor Java de Teste",
			      "empresa_nome": "Empresa Ficticia",
			      "horario_registro": "2026-11-09T10:30:15.12345",
			      "forma_trabalho": "híbrido",
			      "cargo": "BACKEND",
			      "nivel": "Junior",
			      "nano_id": "Ab_-1234",
			      "slug": "desenvolvedor-java-de-teste",
			      "vaga_easy_apply": false,
			      "vaga_verificada_por_ia": true,
			      "alto_indice_candidaturas": false,
			      "vaga_encerrada": false,
			      "plataforma": "LINKEDIN",
			      "campo_que_nao_existia": { "a": 1 }
			    }
			  ],
			  "pagina_atual": 0,
			  "quantidade_itens": 10,
			  "itens_totais": 1374,
			  "ultima_pagina": 137,
			  "tem_proxima_pagina": true,
			  "outro_campo_novo": "x"
			}
			""";

	private HttpServer server;

	private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();

	private final List<Received> received = new CopyOnWriteArrayList<>();

	private final List<Duration> sleeps = new ArrayList<>();

	private final List<MeuPadrinhoJobSource> clients = new ArrayList<>();

	@BeforeEach
	void startServer() throws IOException {
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.server.createContext("/", this::handle);
		this.server.start();
	}

	/** Every client of a test is closed at the end of it. */
	private MeuPadrinhoJobSource closedAfterTheTest(MeuPadrinhoJobSource client) {
		this.clients.add(client);
		return client;
	}

	@AfterEach
	void stopServer() {
		this.clients.forEach(MeuPadrinhoJobSource::close);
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

	private record Received(String method, String path, String rawQuery, String userAgent, long nanos) {

	}

	private void handle(HttpExchange exchange) throws IOException {
		this.received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
				exchange.getRequestURI().getRawQuery(), exchange.getRequestHeaders().getFirst("User-Agent"),
				System.nanoTime()));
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
		return "http://127.0.0.1:" + this.server.getAddress().getPort() + "/api";
	}

	private MeuPadrinhoProperties properties(String baseUrl, boolean enabled, Duration minInterval, int maxRetries,
			Duration backoff, Duration maxRetryWait) {
		return new MeuPadrinhoProperties(baseUrl, enabled, minInterval, maxRetries, backoff, maxRetryWait,
				Duration.ofSeconds(5));
	}

	private MeuPadrinhoJobSource source(Duration minInterval, int maxRetries, Duration backoff, Duration maxRetryWait) {
		return source(properties(baseUrl(), true, minInterval, maxRetries, backoff, maxRetryWait));
	}

	private MeuPadrinhoJobSource source(MeuPadrinhoProperties properties) {
		return closedAfterTheTest(
				new MeuPadrinhoJobSource(properties, CLOCK, JsonMapper.builder().build(), this.sleeps::add));
	}

	private MeuPadrinhoJobSource source(Duration minInterval, int maxRetries, Duration backoff) {
		return source(minInterval, maxRetries, backoff, Duration.ofMinutes(2));
	}

	/** The wait is counted from the 429, so it is a little less than the asked time. */
	private static void assertAbout(Duration actual, Duration expected) {
		assertThat(actual).isBetween(expected.minusSeconds(2), expected);
	}

	private MeuPadrinhoJobSource source() {
		return source(Duration.ZERO, 3, Duration.ofSeconds(30));
	}

	@Test
	void asksOnlyForPageZeroOfTheVagasPathWithoutFilters() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(1);
		assertThat(this.received.get(0).method()).isEqualTo("GET");
		assertThat(this.received.get(0).path()).isEqualTo("/api/vagas");
		assertThat(this.received.get(0).rawQuery()).isEqualTo("page=0");
	}

	@Test
	void sendsEveryFilterRepeatingTheParameterForManyValues() {
		this.replies.add(Reply.status(204));
		JobFilter filter = new JobFilter(Set.of(Level.MID, Level.JUNIOR), Set.of(Area.DATA, Area.BACKEND),
				Set.of(WorkMode.HYBRID), Set.of(ContractType.PJ, ContractType.CLT), "java spring");

		source().fetchLatest(filter);

		assertThat(this.received.get(0).rawQuery())
			.isEqualTo("page=0&niveis=Junior&niveis=Pleno&cargos=BACKEND&cargos=DADOS&formasTrabalho=H%C3%ADbrido"
					+ "&tiposContratacao=clt&tiposContratacao=pj&termoBusca=java%20spring");
	}

	@Test
	void neverAsksForAnotherPageEvenWhenTheListSaysThereIsMore() {
		this.replies.add(Reply.ok(ONE_JOB));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(1);
		assertThat(this.received.get(0).rawQuery()).startsWith("page=0").doesNotContain("page=1");
	}

	@Test
	void blankSearchTermIsNotSent() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(new JobFilter(null, null, null, null, "   "));

		assertThat(this.received.get(0).rawQuery()).isEqualTo("page=0");
	}

	@Test
	void baseUrlWithTrailingSlashStillWorks() {
		this.replies.add(Reply.status(204));
		MeuPadrinhoProperties properties = properties(baseUrl() + "/", true, Duration.ZERO, 0, Duration.ZERO,
				Duration.ZERO);

		source(properties).fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).path()).isEqualTo("/api/vagas");
	}

	@Test
	void sendsAGenericUserAgentWithoutPersonalData() {
		this.replies.add(Reply.status(204));

		source().fetchLatest(JobFilter.empty());

		assertThat(this.received.get(0).userAgent()).isEqualTo("search-job/0.1 (study project)").doesNotContain("@");
	}

	@Test
	void parsesTheEnvelopeAndMapsTheJobsIgnoringUnknownFields() {
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.totalInSource()).isEqualTo(1374);
		assertThat(result.jobs()).hasSize(1);
		Job job = result.jobs().get(0);
		assertThat(job.getSource()).isEqualTo(Source.MEU_PADRINHO);
		assertThat(job.getExternalId()).isEqualTo("Ab_-1234");
		assertThat(job.getSlug()).isEqualTo("desenvolvedor-java-de-teste");
		assertThat(job.getTitle()).isEqualTo("Desenvolvedor Java de Teste");
		assertThat(job.getCompany()).isEqualTo("Empresa Ficticia");
		assertThat(job.getPlatform()).isEqualTo("LINKEDIN");
		assertThat(job.getLevel()).isEqualTo(Level.JUNIOR);
		assertThat(job.getArea()).isEqualTo(Area.BACKEND);
		assertThat(job.getWorkMode()).isEqualTo(WorkMode.HYBRID);
		assertThat(job.isActive()).isTrue();
		assertThat(job.getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 11, 9, 10, 30, 15, 123_450_000));
		assertThat(job.getSyncedAt()).isEqualTo(LocalDateTime.of(2026, 11, 10, 12, 0));
	}

	@Test
	void skipsItemsWithoutIdOrTitle() {
		this.replies.add(Reply.ok("""
				{"vagas": [
				  {"titulo_vaga": "Sem id", "nano_id": null},
				  {"titulo_vaga": "", "nano_id": "XyZ12345"},
				  {"titulo_vaga": "Vaga boa", "nano_id": "Ok123456", "vaga_encerrada": true}
				], "itens_totais": 3}
				"""));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("Ok123456");
		assertThat(result.jobs().get(0).isActive()).isFalse();
		assertThat(result.totalInSource()).isEqualTo(3);
	}

	@Test
	void status204MeansNoJobs() {
		this.replies.add(Reply.status(204));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).isEmpty();
		assertThat(result.totalInSource()).isZero();
	}

	@Test
	void retriesAfter429UsingTheRetryAfterHeader() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source(Duration.ZERO, 3, Duration.ofSeconds(30)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(7));
		assertThat(result.jobs()).hasSize(1);
	}

	@Test
	void retriesAfter429UsingTheBackoffWhenThereIsNoRetryAfter() {
		this.replies.add(Reply.status(429));
		this.replies.add(Reply.ok(ONE_JOB));

		source(Duration.ZERO, 3, Duration.ofSeconds(42)).fetchLatest(JobFilter.empty());

		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(42));
	}

	@Test
	void unreadableRetryAfterFallsBackToTheBackoff() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "daqui a pouco")));
		this.replies.add(Reply.ok(ONE_JOB));

		source(Duration.ZERO, 3, Duration.ofSeconds(42)).fetchLatest(JobFilter.empty());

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
		MeuPadrinhoJobSource source = source(Duration.ZERO, 2, Duration.ofSeconds(1));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("429");

		assertThat(this.received).hasSize(3);
		assertThat(this.sleeps).hasSize(2);
	}

	@Test
	void doesNotRetryWhenMaxRetriesIsZero() {
		this.replies.add(Reply.status(429));
		MeuPadrinhoJobSource source = source(Duration.ZERO, 0, Duration.ofSeconds(1));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);

		assertThat(this.received).hasSize(1);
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
	void unreadableJsonThrows() {
		this.replies.add(Reply.ok("isto nao e json"));

		assertThatThrownBy(() -> source().fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
	}

	@Test
	void unreachableServerThrows() {
		MeuPadrinhoJobSource source = source();
		this.server.stop(0);

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
	}

	@Test
	void waitsTheMinimumIntervalBetweenRequests() {
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.status(204));
		MeuPadrinhoJobSource source = source(Duration.ofHours(1), 3, Duration.ofSeconds(30));

		source.fetchLatest(JobFilter.empty());
		assertThat(this.sleeps).isEmpty();
		source.fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).hasSize(1);
		assertThat(this.sleeps.get(0)).isGreaterThan(Duration.ofMinutes(59)).isLessThanOrEqualTo(Duration.ofHours(1));
	}

	@Test
	void disabledSourceThrowsWithoutAnyRequest() {
		MeuPadrinhoJobSource source = source(
				properties(baseUrl(), false, Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2)));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceDisabledException.class)
			.hasMessage("Meu Padrinho source is disabled");

		assertThat(source.enabled()).isFalse();
		assertThat(this.received).isEmpty();
	}

	@Test
	void pageHasTenJobsAndEnabledFollowsTheProperties() {
		assertThat(source().pageSize()).isEqualTo(10);
		assertThat(source().enabled()).isTrue();
	}

	@Test
	void retryAfterAboveTheCapThrowsWithoutWaitingOrRetrying() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "300")));
		this.replies.add(Reply.ok(ONE_JOB));
		MeuPadrinhoJobSource source = source(Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("Meu Padrinho rate limited, retry after 300 s");

		assertThat(this.received).hasSize(1);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void retryAfterEqualToTheCapIsAccepted() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "120")));
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source(Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2))
			.fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofMinutes(2));
	}

	@Test
	void retryAfterDateAboveTheCapThrows() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "Tue, 10 Nov 2026 12:10:00 GMT")));
		MeuPadrinhoJobSource source = source(Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class)
			.hasMessage("Meu Padrinho rate limited, retry after 600 s");

		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void retryAfterDateInThePastMeansNoWait() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "Tue, 10 Nov 2026 11:00:00 GMT")));
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void negativeRetryAfterMeansNoWait() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "-5")));
		this.replies.add(Reply.ok(ONE_JOB));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(this.received).hasSize(2);
		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void interruptionWhileWaitingThrowsAndKeepsTheThreadInterrupted() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		MeuPadrinhoProperties properties = properties(baseUrl(), true, Duration.ZERO, 3, Duration.ofSeconds(30),
				Duration.ofMinutes(2));
		MeuPadrinhoJobSource source = closedAfterTheTest(
				new MeuPadrinhoJobSource(properties, CLOCK, JsonMapper.builder().build(), (duration) -> {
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
	void waitAfter429AlsoHoldsBackTheNextCall() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "7")));
		this.replies.add(Reply.status(204));
		MeuPadrinhoJobSource source = source(Duration.ZERO, 0, Duration.ofSeconds(30), Duration.ofMinutes(2));

		assertThatThrownBy(() -> source.fetchLatest(JobFilter.empty())).isInstanceOf(JobSourceException.class);
		assertThat(this.sleeps).isEmpty();

		source.fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).hasSize(1);
		assertAbout(this.sleeps.get(0), Duration.ofSeconds(7));
	}

	@Test
	void nullItemInTheListIsSkipped() {
		this.replies.add(Reply.ok("""
				{"vagas": [null, {"titulo_vaga": "Vaga boa", "nano_id": "Ok123456"}], "itens_totais": 2}
				"""));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).extracting(Job::getExternalId).containsExactly("Ok123456");
		assertThat(result.totalInSource()).isEqualTo(2);
	}

	@Test
	void totalWithoutItensTotaisCountsTheItemsReadBeforeDiscardingInvalidOnes() {
		this.replies.add(Reply.ok("""
				{"vagas": [null, {"titulo_vaga": "Sem id"}, {"titulo_vaga": "Vaga boa", "nano_id": "Ok123456"}]}
				"""));

		JobSearchResult result = source().fetchLatest(JobFilter.empty());

		assertThat(result.jobs()).hasSize(1);
		assertThat(result.totalInSource()).isEqualTo(3);
	}

	@Test
	void noWaitWhenTheMinimumIntervalIsZero() {
		this.replies.add(Reply.status(204));
		this.replies.add(Reply.status(204));
		MeuPadrinhoJobSource source = source();

		source.fetchLatest(JobFilter.empty());
		source.fetchLatest(JobFilter.empty());

		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void jobFilterWithNullsIsEmptyAndTrimsTheTerm() {
		JobFilter filter = new JobFilter(null, null, null, null, "  java ");

		assertThat(filter.levels()).isEmpty();
		assertThat(filter.areas()).isEmpty();
		assertThat(filter.workModes()).isEmpty();
		assertThat(filter.contractTypes()).isEmpty();
		assertThat(filter.searchTerm()).isEqualTo("java");
	}

	@ParameterizedTest
	@EnumSource(Level.class)
	void everyLevelHasAnApiValueThatMapsBackToIt(Level level) {
		assertThat(MeuPadrinhoJobMapper.toLevel(MeuPadrinhoJobSource.levelValue(level))).isEqualTo(level);
	}

	@ParameterizedTest
	@EnumSource(Area.class)
	void everyAreaHasAnApiValueThatMapsBackToIt(Area area) {
		assertThat(MeuPadrinhoJobMapper.toArea(MeuPadrinhoJobSource.areaValue(area))).isEqualTo(area);
	}

	@ParameterizedTest
	@EnumSource(WorkMode.class)
	void everyWorkModeHasAnApiValueThatMapsBackToIt(WorkMode workMode) {
		assertThat(MeuPadrinhoJobMapper.toWorkMode(MeuPadrinhoJobSource.workModeValue(workMode))).isEqualTo(workMode);
	}

	@Test
	void translatesFilterValuesToTheApiValues() {
		assertThat(MeuPadrinhoJobSource.levelValue(Level.INTERN)).isEqualTo("Estagio");
		assertThat(MeuPadrinhoJobSource.levelValue(Level.MID)).isEqualTo("Pleno");
		assertThat(MeuPadrinhoJobSource.levelValue(Level.TECH_LEAD)).isEqualTo("Techlead");
		assertThat(MeuPadrinhoJobSource.levelValue(Level.COORDINATOR)).isEqualTo("Coordenador");
		assertThat(MeuPadrinhoJobSource.areaValue(Area.DATA)).isEqualTo("DADOS");
		assertThat(MeuPadrinhoJobSource.areaValue(Area.AI)).isEqualTo("IA");
		assertThat(MeuPadrinhoJobSource.areaValue(Area.PRODUCT)).isEqualTo("PRODUTO");
		assertThat(MeuPadrinhoJobSource.areaValue(Area.DEVOPS)).isEqualTo("DEVOPS");
		assertThat(MeuPadrinhoJobSource.workModeValue(WorkMode.REMOTE)).isEqualTo("Remoto");
		assertThat(MeuPadrinhoJobSource.workModeValue(WorkMode.ONSITE)).isEqualTo("Presencial");
		assertThat(MeuPadrinhoJobSource.workModeValue(WorkMode.HYBRID)).isEqualTo("Híbrido");
		assertThat(MeuPadrinhoJobSource.contractValue(ContractType.CLT)).isEqualTo("clt");
		assertThat(MeuPadrinhoJobSource.contractValue(ContractType.PJ)).isEqualTo("pj");
	}

	// ---- truncated (overflow): only the first page is read

	@Test
	void fullPageIsTruncatedAndShorterPageIsNot() {
		this.replies.add(Reply.ok(listWith(MeuPadrinhoJobSource.PAGE_SIZE)));
		this.replies.add(Reply.ok(listWith(MeuPadrinhoJobSource.PAGE_SIZE - 1)));
		this.replies.add(Reply.status(204));

		assertThat(source().fetchLatest(JobFilter.empty()).truncated()).isTrue();
		assertThat(source().fetchLatest(JobFilter.empty()).truncated()).isFalse();
		assertThat(source().fetchLatest(JobFilter.empty()).truncated()).isFalse();
	}

	/** A list answer with that many invented jobs. */
	private static String listWith(int count) {
		StringBuilder items = new StringBuilder();
		for (int i = 0; i < count; i++) {
			if (i > 0) {
				items.append(',');
			}
			items.append("{\"titulo_vaga\":\"Vaga ").append(i).append("\",\"nano_id\":\"id").append(i).append("\"}");
		}
		return "{\"vagas\":[" + items + "],\"itens_totais\":500}";
	}

}
