package br.com.searchjob.job.repository;

import br.com.searchjob.job.enums.EnrichmentMethod;
import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface JobRepository extends JpaRepository<Job, Long>, JpaSpecificationExecutor<Job> {

	Optional<Job> findBySourceAndExternalId(Source source, String externalId);

	/** Active jobs of the source that have no description yet (the sync fetches it). */
	List<Job> findBySourceAndActiveTrueAndDescriptionIsNull(Source source, Pageable pageable);

	/**
	 * Ids of the active jobs (with or without description: the text pass reads the title
	 * of the ones with none), no technology at all and no enrichment mark of the given
	 * method yet, newest first (higher id first), only those with an id lower than
	 * {@code beforeId}. Pass {@code Long.MAX_VALUE} for the first block and the last id
	 * of a block for the next one: this keyset paging always moves on, even if a job of a
	 * block could not be read and stays without a mark.
	 */
	@Query("""
			select j.id from Job j
			where j.active = true
			  and j.id < :beforeId
			  and not exists (select 1 from JobTechnology t where t.jobId = j.id)
			  and not exists (select 1 from JobEnrichment e where e.jobId = j.id and e.method = :method)
			order by j.id desc
			""")
	List<Long> findIdsWithoutTechnologies(@Param("method") EnrichmentMethod method, @Param("beforeId") Long beforeId,
			Pageable pageable);

	/**
	 * Active jobs of the source with no level or no work mode, newest first (higher id
	 * first), only those with an id lower than {@code beforeId} (same paging as
	 * {@link #findIdsWithoutTechnologies}).
	 */
	@Query("""
			select j from Job j
			where j.source = :source
			  and j.active = true
			  and (j.level is null or j.workMode is null)
			  and j.id < :beforeId
			order by j.id desc
			""")
	List<Job> findWithoutLevelOrWorkMode(@Param("source") Source source, @Param("beforeId") Long beforeId,
			Pageable pageable);

	/**
	 * Among the given ids, the active jobs that have a description, no technology at all,
	 * the enrichment mark {@code done} (for example TEXT, the cheap reading that must
	 * come first) and no mark of the method {@code missing}, each with how new it is
	 * (publication date, or the sync date when the source gave none). The caller orders
	 * them. The ids go in blocks (a query has a limit of variables).
	 */
	@Query("""
			select j.id as id, coalesce(j.publishedAt, j.syncedAt) as recency from Job j
			where j.id in :ids
			  and j.active = true and j.description is not null and j.description <> ''
			  and not exists (select 1 from JobTechnology t where t.jobId = j.id)
			  and exists (select 1 from JobEnrichment d where d.jobId = j.id and d.method = :done)
			  and not exists (select 1 from JobEnrichment e where e.jobId = j.id and e.method = :missing)
			""")
	List<Recency> findWithoutTechnologiesAmong(@Param("done") EnrichmentMethod done,
			@Param("missing") EnrichmentMethod missing, @Param("ids") Collection<Long> ids);

	/** A job id and how new the job is (see {@link #findWithoutTechnologiesAmong}). */
	interface Recency {

		Long getId();

		LocalDateTime getRecency();

	}

}
