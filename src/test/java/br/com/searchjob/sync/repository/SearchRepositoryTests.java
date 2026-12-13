package br.com.searchjob.sync.repository;

import br.com.searchjob.sync.model.Search;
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
class SearchRepositoryTests {

	private static final String KEY = "MEU_PADRINHO|levels=JUNIOR|areas=BACKEND|workModes=|contractTypes=|term=java";

	@Autowired
	private SearchRepository repository;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	@AfterEach
	void cleanTable() {
		// o banco em memória é compartilhado entre as classes de teste
		this.repository.deleteAll();
	}

	@Test
	void savesASearchAndFindsItByKey() {
		Search saved = this.repository.saveAndFlush(new Search(KEY));

		Search found = this.repository.findByQueryKey(KEY).orElseThrow();

		assertThat(saved.getId()).isNotNull();
		assertThat(found.getId()).isEqualTo(saved.getId());
		assertThat(found.getQueryKey()).isEqualTo(KEY);
	}

	@Test
	void findsNothingForAnUnknownKey() {
		this.repository.saveAndFlush(new Search(KEY));

		assertThat(this.repository.findByQueryKey("MEU_PADRINHO|levels=|areas=|workModes=|contractTypes=|term="))
			.isEmpty();
	}

	@Test
	void lastRunAtStartsNull() {
		this.repository.saveAndFlush(new Search(KEY));

		assertThat(this.repository.findByQueryKey(KEY).orElseThrow().getLastRunAt()).isNull();
	}

	@Test
	void markRunPersistsTheMomentOfTheLastRun() {
		Search search = this.repository.saveAndFlush(new Search(KEY));
		LocalDateTime now = LocalDateTime.of(2026, 12, 13, 8, 30, 15);

		search.markRun(now);
		this.repository.saveAndFlush(search);

		assertThat(this.repository.findByQueryKey(KEY).orElseThrow().getLastRunAt()).isEqualTo(now);
	}

	@Test
	void markRunReplacesThePreviousMoment() {
		Search search = this.repository.saveAndFlush(new Search(KEY));
		search.markRun(LocalDateTime.of(2026, 12, 13, 8, 0));
		this.repository.saveAndFlush(search);
		LocalDateTime later = LocalDateTime.of(2026, 12, 14, 8, 0);

		search.markRun(later);
		this.repository.saveAndFlush(search);

		assertThat(this.repository.findByQueryKey(KEY).orElseThrow().getLastRunAt()).isEqualTo(later);
	}

	@Test
	void doesNotChangeTheKeyOfASavedSearch() {
		Search search = this.repository.saveAndFlush(new Search(KEY));
		LocalDateTime now = LocalDateTime.of(2026, 12, 13, 8, 0);

		search.markRun(now);
		this.repository.saveAndFlush(search);

		assertThat(this.repository.count()).isEqualTo(1);
		assertThat(this.repository.findById(search.getId()).orElseThrow().getQueryKey()).isEqualTo(KEY);
	}

	@Test
	void rejectsTheSameKeyOnADirectInsert() {
		this.repository.saveAndFlush(new Search(KEY));

		assertThatThrownBy(() -> this.jdbc.update("INSERT INTO search (query_key) VALUES (?)", KEY))
			.isInstanceOf(DataAccessException.class)
			.hasMessageContaining("UNIQUE constraint failed");
	}

	@Test
	void rejectsTheSameKeyThroughJpa() {
		this.repository.saveAndFlush(new Search(KEY));

		// No SQLite sobe como JpaSystemException; por isso o serviço checa findByQueryKey
		// antes
		assertThatThrownBy(() -> this.repository.saveAndFlush(new Search(KEY))).isInstanceOf(DataAccessException.class)
			.hasMessageContaining("UNIQUE constraint failed");
	}

}
