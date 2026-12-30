package br.com.searchjob.sync.freehire;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.support.TestTables;
import org.springframework.jdbc.core.JdbcTemplate;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SearchRepository;
import br.com.searchjob.sync.repository.SyncRunRepository;
import br.com.searchjob.sync.service.SyncJobWriter;
import br.com.searchjob.sync.service.SyncWorker;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The freehire settings and bean, and the rule of the technologies with the real sync
 * worker and the real database (in memory) against a local server with invented JSON:
 * only the technologies that are already in the table are linked, and none is created.
 */
@SpringBootTest
class FreehireConfigurationTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private FreehireProperties properties;

	@Autowired
	private FreehireJobSource jobSource;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	private SyncRunRepository runRepository;

	@Autowired
	private SearchRepository searchRepository;

	@Autowired
	private SyncWorker worker;

	@Autowired
	private SyncJobWriter writer;

	@Autowired
	private Clock clock;

	private HttpServer server;

	private FreehireJobSource source;

	@BeforeEach
	void prepare() {
		cleanTables();
	}

	@AfterEach
	void cleanTables() {
		if (this.server != null) {
			this.server.stop(0);
			this.server = null;
		}
		if (this.source != null) {
			this.source.close();
			this.source = null;
		}
		this.runRepository.deleteAll();
		this.searchRepository.deleteAll();
		TestTables.clear(this.jdbcTemplate);
	}

	// ---- settings and bean

	@Test
	void propertiesHaveTheDefaultsOfThePlan() {
		assertThat(this.properties.baseUrl()).isEqualTo("https://freehire.me/api/v1");
		assertThat(this.properties.enabled()).isFalse();
		assertThat(this.properties.countries()).containsExactly("pt", "br");
		assertThat(this.properties.pageSize()).isEqualTo(100);
		assertThat(this.properties.maxPages()).isEqualTo(3);
		assertThat(this.properties.maxAgeDays()).isEqualTo(60);
		assertThat(this.properties.minInterval()).isGreaterThanOrEqualTo(FreehireProperties.MIN_INTERVAL_FLOOR);
		assertThat(this.properties.maxRetries()).isEqualTo(3);
		assertThat(this.properties.retryBackoff()).isEqualTo(Duration.ofSeconds(30));
		assertThat(this.properties.maxRetryWait()).isEqualTo(Duration.ofMinutes(2));
		assertThat(this.properties.requestTimeout()).isEqualTo(Duration.ofSeconds(20));
	}

	@Test
	void freehireSourceIsARegisteredBeanDisabledByDefaultAndFailsWithoutCallingTheApi() {
		assertThat(this.jobSource.source()).isEqualTo(Source.FREEHIRE);
		assertThat(this.jobSource.enabled()).isFalse();
		assertThatThrownBy(() -> this.jobSource.fetchLatest(JobFilter.empty()))
			.isInstanceOf(JobSourceDisabledException.class)
			.hasMessage("Freehire source is disabled");
	}

	@Test
	void valuesCanBeOverridden() {
		Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("sync.freehire.enabled", "true",
				"sync.freehire.countries", "pt,br,es", "sync.freehire.max-pages", "5", "sync.freehire.max-age-days",
				"0", "sync.freehire.min-interval", "1s")));

		FreehireProperties bound = binder.bind("sync.freehire", FreehireProperties.class).get();

		assertThat(bound.enabled()).isTrue();
		assertThat(bound.countries()).containsExactly("pt", "br", "es");
		assertThat(bound.maxPages()).isEqualTo(5);
		assertThat(bound.maxAgeDays()).isZero();
		assertThat(bound.minInterval()).isEqualTo(Duration.ofSeconds(1));
		assertThat(bound.baseUrl()).isEqualTo("https://freehire.me/api/v1");
	}

	@Test
	void theIntervalNeverGoesBelowTheFloorOfTheApi() {
		FreehireProperties low = new FreehireProperties("https://x", true, List.of("pt"), 100, 3, 60,
				Duration.ofMillis(100), 3, Duration.ZERO, Duration.ZERO, Duration.ofSeconds(5));
		FreehireProperties enough = new FreehireProperties("https://x", true, List.of("pt"), 100, 3, 60,
				Duration.ofSeconds(1), 3, Duration.ZERO, Duration.ZERO, Duration.ofSeconds(5));

		assertThat(FreehireProperties.MIN_INTERVAL_FLOOR).isGreaterThanOrEqualTo(Duration.ofMillis(600));
		assertThat(low.withSafeInterval().minInterval()).isEqualTo(FreehireProperties.MIN_INTERVAL_FLOOR);
		assertThat(low.withSafeInterval().baseUrl()).isEqualTo("https://x");
		assertThat(enough.withSafeInterval()).isSameAs(enough);
	}

	// ---- technologies: the real worker, the real table

	private static final String ANSWER = """
			{"data": [
			  {"public_slug": "vaga-java-1", "title": "Vaga Java 1", "skills": ["java", "sql-server", "agile", "user-stories"]},
			  {"public_slug": "vaga-sem-skills-2", "title": "Vaga sem skills", "skills": ["agile"]}
			], "meta": {"total": 2, "limit": 100, "offset": 0}}
			""";

	private FreehireJobSource sourceAnswering(String body) throws IOException {
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.server.createContext("/", (exchange) -> {
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		this.server.start();
		FreehireProperties local = new FreehireProperties(
				"http://127.0.0.1:" + this.server.getAddress().getPort() + "/api/v1", true, List.of("pt", "br"), 100, 3,
				60, Duration.ZERO, 3, Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofSeconds(5));
		this.source = new FreehireJobSource(local, this.clock, JsonMapper.builder().build(),
				() -> this.technologyRepository.findAll().stream().map(Technology::getName).toList());
		return this.source;
	}

	private SyncRun runOn(FreehireJobSource source) {
		SyncRun run = this.runRepository.save(new SyncRun(Source.FREEHIRE, LocalDateTime.now(this.clock)));
		this.worker.run(run.getId(), source, List.of(JobFilter.empty()));
		return this.runRepository.findById(run.getId()).orElseThrow();
	}

	private List<String> linkedNames(String externalId) {
		Job job = this.jobRepository.findBySourceAndExternalId(Source.FREEHIRE, externalId).orElseThrow();
		return this.jobTechnologyRepository.findByJobId(job.getId())
			.stream()
			.map(JobTechnology::getTechnologyId)
			.map((id) -> this.technologyRepository.findById(id).orElseThrow().getName())
			.toList();
	}

	@Test
	void freehireLinksOnlyTechnologiesThatAlreadyExistAndCreatesNone() throws IOException {
		this.technologyRepository.save(new Technology("Java"));
		this.technologyRepository.save(new Technology("SQL Server"));
		this.technologyRepository.save(new Technology("Docker"));

		SyncRun run = runOn(sourceAnswering(ANSWER));

		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(this.jobRepository.findAll()).hasSize(2);
		assertThat(linkedNames("vaga-java-1")).containsExactlyInAnyOrder("Java", "SQL Server");
		assertThat(linkedNames("vaga-sem-skills-2")).isEmpty();
		// "agile" and "user-stories" were not made into technologies
		assertThat(this.technologyRepository.findAll()).extracting(Technology::getName)
			.containsExactlyInAnyOrder("Java", "SQL Server", "Docker");
	}

	@Test
	void freehireWithAnEmptyTechnologyTableLinksAndCreatesNothing() throws IOException {
		SyncRun run = runOn(sourceAnswering(ANSWER));

		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(this.jobRepository.findAll()).hasSize(2);
		assertThat(this.jobTechnologyRepository.findAll()).isEmpty();
		assertThat(this.technologyRepository.findAll()).isEmpty();
	}

	@Test
	void theWriterStillCreatesTechnologiesForTheSourcesThatNeedItLikeItJobsAndApiBr() {
		Job job = Job.builder()
			.source(Source.ITJOBS)
			.externalId("it-1")
			.title("Vaga de outra fonte")
			.active(true)
			.syncedAt(LocalDateTime.now(this.clock))
			.build();

		Long id = this.writer.saveNew(job, List.of("Kotlin"));

		assertThat(this.technologyRepository.findByNameIgnoreCase("Kotlin")).isPresent();
		assertThat(this.jobTechnologyRepository.findByJobId(id)).hasSize(1);
	}

}
