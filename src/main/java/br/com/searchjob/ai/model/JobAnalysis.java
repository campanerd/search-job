package br.com.searchjob.ai.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * What the model found in a job posting: the list of requirements, as JSON text, kept so
 * the same job is not sent to the model twice. It belongs to the job, not to a user: the
 * comparison with each user's skills is made every time it is read.
 */
@Entity
@Table(name = "job_analysis")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobAnalysis {

	@Id
	@Column(columnDefinition = "INTEGER")
	private Long jobId;

	@Column(nullable = false, columnDefinition = "TEXT")
	private String requirements;

	@Column(nullable = false, length = 100)
	private String model;

	@Column(nullable = false)
	private LocalDateTime createdAt;

	public JobAnalysis(Long jobId, String requirements, String model, LocalDateTime createdAt) {
		this.jobId = jobId;
		replace(requirements, model, createdAt);
	}

	/** A new analysis of the same job replaces the old one. */
	public void replace(String requirements, String model, LocalDateTime createdAt) {
		this.requirements = requirements;
		this.model = model;
		this.createdAt = createdAt;
	}

}
