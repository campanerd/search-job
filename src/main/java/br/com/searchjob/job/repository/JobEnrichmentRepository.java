package br.com.searchjob.job.repository;

import br.com.searchjob.job.enums.EnrichmentMethod;
import br.com.searchjob.job.model.JobEnrichment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface JobEnrichmentRepository extends JpaRepository<JobEnrichment, JobEnrichment.Key> {

	/** True when the job was already read by this method. */
	boolean existsByJobIdAndMethod(Long jobId, EnrichmentMethod method);

	List<JobEnrichment> findByJobId(Long jobId);

}
