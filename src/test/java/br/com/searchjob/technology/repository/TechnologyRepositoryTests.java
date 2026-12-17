package br.com.searchjob.technology.repository;

import br.com.searchjob.technology.model.Technology;
import org.springframework.jdbc.core.JdbcTemplate;
import br.com.searchjob.support.TestTables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class TechnologyRepositoryTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private TechnologyRepository repository;

	@BeforeEach
	void cleanTable() {
		TestTables.clear(this.jdbcTemplate);
	}

	@Test
	void savesATechnologyAndFindsItByName() {
		Technology saved = this.repository.saveAndFlush(new Technology("Java"));

		Technology found = this.repository.findByNameIgnoreCase("Java").orElseThrow();

		assertThat(saved.getId()).isNotNull();
		assertThat(found.getId()).isEqualTo(saved.getId());
		assertThat(found.getName()).isEqualTo("Java");
	}

	@Test
	void findsByNameIgnoringCase() {
		this.repository.saveAndFlush(new Technology("Spring Boot"));

		assertThat(this.repository.findByNameIgnoreCase("spring boot")).isPresent();
		assertThat(this.repository.findByNameIgnoreCase("SPRING BOOT")).isPresent();
	}

	@Test
	void findsNothingForAnUnknownName() {
		this.repository.saveAndFlush(new Technology("Java"));

		assertThat(this.repository.findByNameIgnoreCase("Kotlin")).isEmpty();
	}

	@Test
	void rejectsTheSameNameIgnoringCase() {
		this.repository.saveAndFlush(new Technology("Java"));

		assertThatThrownBy(() -> this.repository.saveAndFlush(new Technology("java")))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

}
