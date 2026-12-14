package br.com.searchjob.sync.repository;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SyncRunRepository extends JpaRepository<SyncRun, Long> {

	Optional<SyncRun> findFirstBySourceOrderByStartedAtDescIdDesc(Source source);

	Optional<SyncRun> findFirstBySourceAndStatusOrderByStartedAtDescIdDesc(Source source, SyncStatus status);

	List<SyncRun> findTop20ByOrderByStartedAtDescIdDesc();

	boolean existsByStatus(SyncStatus status);

	List<SyncRun> findByStatus(SyncStatus status);

	/**
	 * A run with this status that started after the moment (for example, still alive).
	 */
	boolean existsByStatusAndStartedAtAfter(SyncStatus status, LocalDateTime moment);

	/** Runs with this status that started before the moment (for example, abandoned). */
	List<SyncRun> findByStatusAndStartedAtBefore(SyncStatus status, LocalDateTime moment);

}
