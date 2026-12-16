package br.com.searchjob.job.repository;

import br.com.searchjob.job.enums.EnrichmentMethod;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.model.JobEnrichment;
import br.com.searchjob.job.model.JobTechnology;
import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.technology.repository.TechnologyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class JobEnrichmentRepositoryTests {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 10, 30);

	@Autowired
	private JobEnrichmentRepository repository;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private JobTechnologyRepository jobTechnologyRepository;

	@Autowired
	private TechnologyRepository technologyRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@BeforeEach
	void cleanTables() {
		this.repository.deleteAll();
		this.jobTechnologyRepository.deleteAll();
		this.technologyRepository.deleteAll();
		this.jobRepository.deleteAll();
	}

	@Test
	void savesAMarkAndReadsItBack() {
		Job job = saveJob("job00001", "Text", true);

		this.repository.saveAndFlush(new JobEnrichment(job.getId(), EnrichmentMethod.TEXT, 3, NOW));

		JobEnrichment mark = this.repository.findById(new JobEnrichment.Key(job.getId(), EnrichmentMethod.TEXT))
			.orElseThrow();
		assertThat(mark.getTechnologiesFound()).isEqualTo(3);
		assertThat(mark.getCreatedAt()).isEqualTo(NOW);
		assertThat(this.repository.findByJobId(job.getId())).hasSize(1);
	}

	@Test
	void existsByJobAndMethodKeepsTextAndAiApart() {
		Job job = saveJob("job00001", "Text", true);
		this.repository.saveAndFlush(new JobEnrichment(job.getId(), EnrichmentMethod.TEXT, 0, NOW));

		assertThat(this.repository.existsByJobIdAndMethod(job.getId(), EnrichmentMethod.TEXT)).isTrue();
		assertThat(this.repository.existsByJobIdAndMethod(job.getId(), EnrichmentMethod.AI)).isFalse();

		this.repository.saveAndFlush(new JobEnrichment(job.getId(), EnrichmentMethod.AI, 2, NOW));

		assertThat(this.repository.existsByJobIdAndMethod(job.getId(), EnrichmentMethod.AI)).isTrue();
		assertThat(this.repository.findByJobId(job.getId())).hasSize(2);
	}

	@Test
	void savingTheSameJobAndMethodAgainReplacesTheMark() {
		Job job = saveJob("job00001", "Text", true);
		this.repository.saveAndFlush(new JobEnrichment(job.getId(), EnrichmentMethod.TEXT, 0, NOW));

		this.repository.saveAndFlush(new JobEnrichment(job.getId(), EnrichmentMethod.TEXT, 4, NOW.plusDays(1)));

		assertThat(this.repository.findByJobId(job.getId())).singleElement().satisfies((mark) -> {
			assertThat(mark.getTechnologiesFound()).isEqualTo(4);
			assertThat(mark.getCreatedAt()).isEqualTo(NOW.plusDays(1));
		});
	}

	@Test
	void theDatabaseRejectsTwoRowsForTheSameJobAndMethod() {
		Job job = saveJob("job00001", "Text", true);
		this.repository.saveAndFlush(new JobEnrichment(job.getId(), EnrichmentMethod.TEXT, 1, NOW));

		assertThatThrownBy(() -> this.jdbcTemplate.update(
				"INSERT INTO job_enrichment (job_id, method, technologies_found, created_at) VALUES (?, 'TEXT', 0, ?)",
				job.getId(), NOW.toString()))
			.isInstanceOf(DataAccessException.class);
	}

	@Test
	void queueHasActiveJobsNoTechnologyAndNoMarkNewestFirstWithOrWithoutDescription() {
		Job oldest = saveJob("job00001", "Java", true);
		Job noDescription = saveJob("job00002", null, true);
		Job emptyDescription = saveJob("job00003", "", true);
		saveJob("job00004", "Java", false);
		Job withTechnology = saveJob("job00005", "Java", true);
		Technology java = this.technologyRepository.saveAndFlush(new Technology("Java"));
		this.jobTechnologyRepository.saveAndFlush(new JobTechnology(withTechnology.getId(), java.getId()));
		Job marked = saveJob("job00006", "Java", true);
		this.repository.saveAndFlush(new JobEnrichment(marked.getId(), EnrichmentMethod.TEXT, 0, NOW));
		Job newest = saveJob("job00007", "Java", true);

		assertThat(this.jobRepository.findIdsWithoutTechnologies(EnrichmentMethod.TEXT, Long.MAX_VALUE,
				PageRequest.of(0, 10)))
			.containsExactly(newest.getId(), emptyDescription.getId(), noDescription.getId(), oldest.getId());
	}

	@Test
	void queueIsPerMethodAndPagesByTheLastId() {
		Job first = saveJob("job00001", "Java", true);
		Job second = saveJob("job00002", "Java", true);
		Job third = saveJob("job00003", "Java", true);
		this.repository.saveAndFlush(new JobEnrichment(second.getId(), EnrichmentMethod.TEXT, 0, NOW));

		// a TEXT mark does not hide the job from the AI queue
		assertThat(this.jobRepository.findIdsWithoutTechnologies(EnrichmentMethod.AI, Long.MAX_VALUE,
				PageRequest.of(0, 10)))
			.containsExactly(third.getId(), second.getId(), first.getId());
		assertThat(this.jobRepository.findIdsWithoutTechnologies(EnrichmentMethod.TEXT, Long.MAX_VALUE,
				PageRequest.of(0, 1)))
			.containsExactly(third.getId());
		assertThat(this.jobRepository.findIdsWithoutTechnologies(EnrichmentMethod.TEXT, third.getId(),
				PageRequest.of(0, 1)))
			.containsExactly(first.getId());
	}

	private Job saveJob(String externalId, String description, boolean active) {
		return this.jobRepository.saveAndFlush(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Title " + externalId)
			.description(description)
			.active(active)
			.syncedAt(NOW)
			.build());
	}

}
