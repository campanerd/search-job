package br.com.searchjob.jobapplication.repository;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.model.JobApplication;
import br.com.searchjob.jobapplication.model.JobApplicationId;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class JobApplicationRepositoryTests {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 9, 30);

	private static final LocalDateTime LATER = LocalDateTime.of(2026, 12, 2, 18, 45);

	@Autowired
	private JobApplicationRepository repository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private User user;

	private Job job;

	@BeforeEach
	void prepare() {
		cleanTables();
		this.user = this.userRepository.saveAndFlush(new User("Ana"));
		this.job = saveJob("job-1");
	}

	// O banco em memória é compartilhado entre as classes de teste e as chaves
	// estrangeiras do SQLite não estão ligadas: não deixar linhas para trás
	@AfterEach
	void cleanTables() {
		this.repository.deleteAll();
		this.jobRepository.deleteAll();
		this.userRepository.deleteAll();
	}

	@Test
	void savesAndFindsByUser() {
		Job other = saveJob("job-2");
		User bob = this.userRepository.saveAndFlush(new User("Bob"));
		this.repository.saveAndFlush(
				new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.SAVED, "interesting", NOW));
		this.repository
			.saveAndFlush(new JobApplication(this.user.getId(), other.getId(), ApplicationStatus.APPLIED, null, NOW));
		this.repository
			.saveAndFlush(new JobApplication(bob.getId(), this.job.getId(), ApplicationStatus.SAVED, null, NOW));

		assertThat(this.repository.findByUserId(this.user.getId())).extracting(JobApplication::getJobId)
			.containsExactlyInAnyOrder(this.job.getId(), other.getId());
		assertThat(this.repository.findByUserId(bob.getId())).hasSize(1);
	}

	@Test
	void findsByUserAndStatus() {
		Job second = saveJob("job-2");
		Job third = saveJob("job-3");
		this.repository
			.saveAndFlush(new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.SAVED, null, NOW));
		this.repository
			.saveAndFlush(new JobApplication(this.user.getId(), second.getId(), ApplicationStatus.APPLIED, null, NOW));
		this.repository
			.saveAndFlush(new JobApplication(this.user.getId(), third.getId(), ApplicationStatus.SAVED, null, NOW));

		assertThat(this.repository.findByUserIdAndStatus(this.user.getId(), ApplicationStatus.SAVED))
			.extracting(JobApplication::getJobId)
			.containsExactlyInAnyOrder(this.job.getId(), third.getId());
		assertThat(this.repository.findByUserIdAndStatus(this.user.getId(), ApplicationStatus.APPLIED))
			.extracting(JobApplication::getJobId)
			.containsExactly(second.getId());
		assertThat(this.repository.findByUserIdAndStatus(this.user.getId(), ApplicationStatus.REJECTED)).isEmpty();
	}

	@Test
	void existsByUserIdIsTrueOnlyForAUserWithApplications() {
		User bob = this.userRepository.saveAndFlush(new User("Bob"));
		this.repository
			.saveAndFlush(new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.SAVED, null, NOW));

		assertThat(this.repository.existsByUserId(this.user.getId())).isTrue();
		assertThat(this.repository.existsByUserId(bob.getId())).isFalse();
	}

	@Test
	void savingTheSameUserAndJobTwiceKeepsASingleRow() {
		JobApplication application = new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.SAVED,
				null, NOW);
		this.repository.saveAndFlush(application);
		JobApplication loaded = this.repository.findById(new JobApplicationId(this.user.getId(), this.job.getId()))
			.orElseThrow();
		loaded.update(ApplicationStatus.INTERVIEW, "call on monday", LATER);
		this.repository.saveAndFlush(loaded);
		// Objeto novo com a mesma chave: o save() faz merge e não cria outra linha
		this.repository.saveAndFlush(
				new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.DISCARDED, null, LATER));

		assertThat(this.repository.count()).isEqualTo(1);
		assertThat(this.repository.findById(new JobApplicationId(this.user.getId(), this.job.getId()))
			.orElseThrow()
			.getStatus()).isEqualTo(ApplicationStatus.DISCARDED);
	}

	@Test
	void theDatabaseRejectsTheSameUserAndJobTwice() {
		this.repository
			.saveAndFlush(new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.SAVED, null, NOW));

		// Insert direto, sem passar pelo JPA (o save() de uma chave já existente só
		// atualiza)
		assertThatThrownBy(() -> this.jdbcTemplate.update(
				"INSERT INTO job_application (user_id, job_id, status, updated_at) VALUES (?, ?, ?, ?)",
				this.user.getId(), this.job.getId(), "APPLIED", NOW.toString()))
			.isInstanceOf(DataAccessException.class)
			.hasMessageContaining("UNIQUE constraint failed");
	}

	@Test
	void statusIsStoredAsText() {
		this.repository.saveAndFlush(
				new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.INTERVIEW, null, NOW));

		assertThat(this.jdbcTemplate.queryForObject("SELECT status FROM job_application WHERE user_id = ?",
				String.class, this.user.getId()))
			.isEqualTo("INTERVIEW");
	}

	@Test
	void persistsLongNotesAndNullNotes() {
		Job second = saveJob("job-2");
		String longNotes = "n".repeat(5000);
		this.repository.saveAndFlush(
				new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.SAVED, longNotes, NOW));
		this.repository
			.saveAndFlush(new JobApplication(this.user.getId(), second.getId(), ApplicationStatus.SAVED, null, NOW));

		assertThat(this.repository.findById(new JobApplicationId(this.user.getId(), this.job.getId()))
			.orElseThrow()
			.getNotes()).isEqualTo(longNotes);
		assertThat(this.repository.findById(new JobApplicationId(this.user.getId(), second.getId()))
			.orElseThrow()
			.getNotes()).isNull();
	}

	@Test
	void persistsAppliedAtAndKeepsItAcrossStatusChanges() {
		this.repository
			.saveAndFlush(new JobApplication(this.user.getId(), this.job.getId(), ApplicationStatus.SAVED, null, NOW));
		JobApplicationId id = new JobApplicationId(this.user.getId(), this.job.getId());
		assertThat(this.repository.findById(id).orElseThrow().getAppliedAt()).isNull();

		JobApplication loaded = this.repository.findById(id).orElseThrow();
		loaded.update(ApplicationStatus.APPLIED, null, LATER);
		this.repository.saveAndFlush(loaded);
		loaded = this.repository.findById(id).orElseThrow();
		loaded.update(ApplicationStatus.REJECTED, null, LATER.plusDays(1));
		this.repository.saveAndFlush(loaded);

		JobApplication reloaded = this.repository.findById(id).orElseThrow();
		assertThat(reloaded.getAppliedAt()).isEqualTo(LATER);
		assertThat(reloaded.getUpdatedAt()).isEqualTo(LATER.plusDays(1));
		assertThat(reloaded.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
	}

	private Job saveJob(String externalId) {
		return this.jobRepository.saveAndFlush(Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title("Backend Developer")
			.active(true)
			.syncedAt(NOW)
			.build());
	}

}
