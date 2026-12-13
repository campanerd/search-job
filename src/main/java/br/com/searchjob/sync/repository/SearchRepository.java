package br.com.searchjob.sync.repository;

import br.com.searchjob.sync.model.Search;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * On SQLite, saving a second search with an existing {@code queryKey} fails with a
 * {@code JpaSystemException} ("UNIQUE constraint failed"), not with
 * {@code DataIntegrityViolationException}. The service must call {@link #findByQueryKey}
 * before inserting, and must not catch the exception.
 */
public interface SearchRepository extends JpaRepository<Search, Long> {

	Optional<Search> findByQueryKey(String queryKey);

}
