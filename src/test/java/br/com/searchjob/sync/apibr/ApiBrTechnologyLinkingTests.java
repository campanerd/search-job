package br.com.searchjob.sync.apibr;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.support.TestTables;
import org.springframework.jdbc.core.JdbcTemplate;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.job.repository.JobTechnologyRepository;
import br.com.searchjob.sync.service.SyncJobWriter;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An API BR job saved without technologies gets them when it is seen again, and no
 * technology is created from an unknown label (issue #79). Invented issue; real writer on
 * an in-memory database; no network.
 */
@SpringBootTest
class ApiBrTechnologyLinkingTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC);

	private static final String ISSUE = """
			{"title": "Vaga de teste", "url": "https://github.com/exemplo-org/vagas-exemplo/issues/321",
			 "created_at": "2026-12-01T10:30:00Z",
			 "labels": [{"name": "Tecnologia-Exemplo", "type": "label"}, {"name": "Etiqueta Desconhecida", "type": "label"},
			            {"name": "Kotlin", "type": "label"}]}
			""";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private SyncJobWriter writer;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	private final ApiBrJobMapper mapper = new ApiBrJobMapper(CLOCK);

	@BeforeEach
	@AfterEach
	void cleanTables() {
		TestTables.clear(this.jdbcTemplate);
	}

	private ApiBrJobMapper.Mapped map(Map<String, String> index) {
		return this.mapper.toJob(JsonMapper.builder().build().readTree(ISSUE), "exemplo-org/vagas-exemplo", index);
	}

	private List<String> linkedNames(Long jobId) {
		return this.jobTechnologyRepository.findByJobId(jobId)
			.stream()
			.map(JobTechnology::getTechnologyId)
			.map((id) -> this.technologyRepository.findById(id).orElseThrow().getName())
			.sorted()
			.toList();
	}

	@Test
	void aJobSavedBeforeGetsTheTechnologiesOnTheNextSearchAndNoneIsCreatedFromAnUnknownLabel() {
		// First search: the table does not have the technology yet, so only the
		// dictionary
		// (Kotlin) links
		ApiBrJobMapper.Mapped first = map(Map.of());
		Long jobId = this.writer.saveNew(first.job(), first.technologies());
		assertThat(linkedNames(jobId)).containsExactly("Kotlin");

		// The technology is registered (by a profile, another source...); next search
		this.technologyRepository.save(new Technology("Tecnologia Exemplo"));
		Map<String, String> index = ApiBrLabelTranslator
			.technologyIndex(this.technologyRepository.findAll().stream().map(Technology::getName).toList());
		ApiBrJobMapper.Mapped second = map(index);
		this.writer.markSeen(jobId, LocalDateTime.now(CLOCK), true, second.technologies());

		assertThat(linkedNames(jobId)).containsExactly("Kotlin", "Tecnologia Exemplo");
		// Kotlin (dictionary) and the registered one; "Etiqueta Desconhecida" never
		// became one
		assertThat(this.technologyRepository.findAll()).extracting(Technology::getName)
			.containsExactlyInAnyOrder("Kotlin", "Tecnologia Exemplo");
		assertThat(second.unmapped()).containsExactly("etiqueta desconhecida");
		Job job = this.jobRepository.findById(jobId).orElseThrow();
		assertThat(job.isActive()).isTrue();
	}

}
