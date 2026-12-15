package br.com.searchjob.job.model;

import br.com.searchjob.job.enums.EnrichmentMethod;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * A mark that a job was already read by one method of enrichment (see
 * {@link EnrichmentMethod}), so the same job is not read again. A reading that found
 * nothing is marked too ({@code technologiesFound} = 0): that is what makes the passes
 * over old jobs end. One mark per job and method; marking again replaces the old mark.
 */
@Entity
@Table(name = "job_enrichment")
@IdClass(JobEnrichment.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobEnrichment {

	@Id
	@Column(columnDefinition = "INTEGER")
	private Long jobId;

	@Id
	@Enumerated(EnumType.STRING)
	@Column(length = 10)
	private EnrichmentMethod method;

	@Column(nullable = false)
	private int technologiesFound;

	@Column(nullable = false)
	private LocalDateTime createdAt;

	public JobEnrichment(Long jobId, EnrichmentMethod method, int technologiesFound, LocalDateTime createdAt) {
		this.jobId = jobId;
		this.method = method;
		this.technologiesFound = technologiesFound;
		this.createdAt = createdAt;
	}

	/** Composite key of {@link JobEnrichment}: one mark per job and method. */
	public record Key(Long jobId, EnrichmentMethod method) implements Serializable {

	}

}
