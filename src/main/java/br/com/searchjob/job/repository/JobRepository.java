package br.com.searchjob.job.repository;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface JobRepository extends JpaRepository<Job, Long>, JpaSpecificationExecutor<Job> {

	Optional<Job> findBySourceAndExternalId(Source source, String externalId);

	/** Active jobs of the source that have no description yet (the sync fetches it). */
	List<Job> findBySourceAndActiveTrueAndDescriptionIsNull(Source source, Pageable pageable);

}
