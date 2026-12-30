package br.com.searchjob.sync.meupadrinho;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.sync.JobDetails;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.JobSourceRateLimitedException;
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
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Detail, technologies and open-job check of Meu Padrinho, against a local HTTP server
 * that answers invented JSON. Nothing here ever reaches the real Meu Padrinho.
 */
@Timeout(30)
class MeuPadrinhoJobDetailsTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneOffset.UTC);

	// Invented. It also has the fields we must never read or store.
	private static final String DETAIL = """
			{
			  "nano_id": "Ab_-1234",
			  "descricao_vaga": "  Vaga ficticia de Java para testes.  ",
			  "link_vaga": "https://empresa-ficticia.example/vagas/1",
			  "local": "Santa Luzia, MG",
			  "tipo_contrato": "CLT",
			  "salario": "R$ 3.000 a R$ 4.000",
			  "nome_empresa": "Empresa Ficticia",
			  "requisitos_tecnicos": "Java; SQL",
			  "nivel_vaga": "Júnior",
			  "vaga_encerrada": false,
			  "recruter": "Pessoa Ficticia",
			  "email_contato": "pessoa@ficticio.example",
			  "horario_registro": "2026-11-09T13:30:15.12345"
			}
			""";

	private static final String TECHNOLOGIES = """
			{"nanoId": "Ab_-1234", "tecnologias_vaga": ["Java", " SQL ", "", null], "tecnologias_usuario": [],
			 "match_vaga": 0.0}
			""";

	private HttpServer server;

	private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();

	private final List<String> paths = new CopyOnWriteArrayList<>();

	private final List<Duration> sleeps = new ArrayList<>();

	private record Reply(int status, String body, Map<String, String> headers) {

		static Reply ok(String body) {
			return new Reply(200, body, Map.of());
		}

		static Reply status(int status) {
			return new Reply(status, "", Map.of());
		}

	}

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

	private void handle(HttpExchange exchange) throws IOException {
		this.paths.add(exchange.getRequestURI().getPath());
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
			exchange.sendResponseHeaders(reply.status(), bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		}
		exchange.close();
	}

	private MeuPadrinhoJobSource source(boolean enabled, int maxRetries) {
		String baseUrl = "http://127.0.0.1:" + this.server.getAddress().getPort() + "/api";
		MeuPadrinhoProperties properties = new MeuPadrinhoProperties(baseUrl, enabled, Duration.ZERO, maxRetries,
				Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofSeconds(5));
		return closedAfterTheTest(
				new MeuPadrinhoJobSource(properties, CLOCK, JsonMapper.builder().build(), this.sleeps::add));
	}

	private MeuPadrinhoJobSource source() {
		return source(true, 3);
	}

	private static Job job(String externalId) {
		return Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Vaga")
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 11, 1, 10, 0))
			.build();
	}

	@Test
	void supportsDetailsAndTheOpenCheck() {
		assertThat(source().supportsDetails()).isTrue();
		assertThat(source().supportsOpenCheck()).isTrue();
	}

	@Test
	void readsTheDetailAndTheTechnologiesOfTheJob() {
		this.replies.add(Reply.ok(DETAIL));
		this.replies.add(Reply.ok(TECHNOLOGIES));

		JobDetails details = source().fetchDetails(job("Ab_-1234")).orElseThrow();

		assertThat(this.paths).containsExactly("/api/vagas/Ab_-1234", "/api/vagas/Ab_-1234/tecnologias");
		assertThat(details.description()).isEqualTo("Vaga ficticia de Java para testes.");
		assertThat(details.url()).isEqualTo("https://empresa-ficticia.example/vagas/1");
		assertThat(details.city()).isEqualTo("Santa Luzia");
		assertThat(details.state()).isEqualTo("MG");
		assertThat(details.contractType()).isEqualTo(ContractType.CLT);
		assertThat(details.technologies()).containsExactly("Java", "SQL");
	}

	@Test
	void neverCarriesTheSalaryOrDataAboutTheRecruiter() {
		this.replies.add(Reply.ok(DETAIL));
		this.replies.add(Reply.ok(TECHNOLOGIES));

		JobDetails details = source().fetchDetails(job("Ab_-1234")).orElseThrow();

		// JobDetails has no salary, recruiter or e-mail field at all; and nothing from
		// them leaks into the text fields
		assertThat(JobDetails.class.getRecordComponents()).extracting("name")
			.containsExactly("description", "url", "city", "state", "contractType", "technologies");
		assertThat(details.toString()).doesNotContain("Pessoa Ficticia", "ficticio.example", "3.000");
		assertThat(MeuPadrinhoDetailResponse.Detail.class.getRecordComponents()).extracting("name")
			.doesNotContain("recruiter", "email", "salary");
	}

	@Test
	void technologiesWith404MeanNoTechnologiesAndTheDetailIsKept() {
		this.replies.add(Reply.ok(DETAIL));
		this.replies.add(Reply.status(404));

		JobDetails details = source().fetchDetails(job("Ab_-1234")).orElseThrow();

		assertThat(details.technologies()).isEmpty();
		assertThat(details.description()).isNotBlank();
	}

	@Test
	void technologiesThatFailWithAServerErrorFailTheWholeDetail() {
		this.replies.add(Reply.ok(DETAIL));
		this.replies.add(Reply.status(500));

		assertThatThrownBy(() -> source().fetchDetails(job("Ab_-1234"))).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("500");
	}

	@Test
	void detailWithNoBodyMeansNothingToAdd() {
		this.replies.add(Reply.status(204));

		Optional<JobDetails> details = source().fetchDetails(job("Ab_-1234"));

		assertThat(details).isEmpty();
		assertThat(this.paths).hasSize(1);
	}

	@Test
	void detailServerErrorAndUnreadableJsonThrow() {
		this.replies.add(Reply.status(500));
		assertThatThrownBy(() -> source().fetchDetails(job("Ab_-1234"))).isInstanceOf(JobSourceException.class);

		this.replies.add(Reply.ok("isto nao e json"));
		assertThatThrownBy(() -> source().fetchDetails(job("Ab_-1234"))).isInstanceOf(JobSourceException.class);
	}

	@Test
	void detailWaitsAfter429UsingRetryAfterAndTriesAgain() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "5")));
		this.replies.add(Reply.ok(DETAIL));
		this.replies.add(Reply.ok(TECHNOLOGIES));

		Optional<JobDetails> details = source().fetchDetails(job("Ab_-1234"));

		assertThat(details).isPresent();
		// The fake sleeper does not let time pass, so the next request (technologies)
		// waits
		// for the same block again; with the real one it is already over
		assertThat(this.sleeps).isNotEmpty();
		assertThat(this.sleeps.get(0)).isBetween(Duration.ofSeconds(3), Duration.ofSeconds(5));
		assertThat(this.paths).hasSize(3);
	}

	@Test
	void retryAfterAboveTheCapThrowsRateLimitedWithoutWaiting() {
		this.replies.add(new Reply(429, "", Map.of("Retry-After", "600")));

		assertThatThrownBy(() -> source().fetchDetails(job("Ab_-1234")))
			.isInstanceOf(JobSourceRateLimitedException.class);

		assertThat(this.sleeps).isEmpty();
	}

	@Test
	void persistent429ThrowsRateLimited() {
		for (int i = 0; i < 4; i++) {
			this.replies.add(Reply.status(429));
		}

		assertThatThrownBy(() -> source(true, 1).isOpen(job("Ab_-1234")))
			.isInstanceOf(JobSourceRateLimitedException.class)
			.hasMessageContaining("429");
	}

	@Test
	void jobIdThatIsNotAnIdIsRefusedWithoutAnyRequest() {
		assertThatThrownBy(() -> source().fetchDetails(job("../admin"))).isInstanceOf(JobSourceException.class);
		assertThatThrownBy(() -> source().isOpen(job("a b"))).isInstanceOf(JobSourceException.class);
		assertThatThrownBy(() -> source().isOpen(job(null))).isInstanceOf(JobSourceException.class);

		assertThat(this.paths).isEmpty();
	}

	@Test
	void disabledSourceNeverMakesARequest() {
		MeuPadrinhoJobSource disabled = source(false, 3);

		assertThatThrownBy(() -> disabled.fetchDetails(job("Ab_-1234"))).isInstanceOf(JobSourceDisabledException.class);
		assertThatThrownBy(() -> disabled.isOpen(job("Ab_-1234"))).isInstanceOf(JobSourceDisabledException.class);

		assertThat(this.paths).isEmpty();
	}

	@Test
	void openCheckReadsVagaEncerradaOfTheDetail() {
		this.replies.add(Reply.ok(DETAIL));
		this.replies.add(Reply.ok("{\"vaga_encerrada\": true}"));
		this.replies.add(Reply.ok("{\"descricao_vaga\": \"sem a flag\"}"));
		this.replies.add(Reply.status(204));

		MeuPadrinhoJobSource source = source();

		assertThat(source.isOpen(job("Ab_-1234"))).contains(true);
		assertThat(source.isOpen(job("Ab_-1234"))).contains(false);
		assertThat(source.isOpen(job("Ab_-1234"))).isEmpty();
		assertThat(source.isOpen(job("Ab_-1234"))).isEmpty();
		// Only the detail is read, never the technologies
		assertThat(this.paths).containsOnly("/api/vagas/Ab_-1234");
	}

	@Test
	void openCheckWith404Throws() {
		this.replies.add(Reply.status(404));

		assertThatThrownBy(() -> source().isOpen(job("Ab_-1234"))).isInstanceOf(JobSourceException.class)
			.hasMessageContaining("404");
	}

}
