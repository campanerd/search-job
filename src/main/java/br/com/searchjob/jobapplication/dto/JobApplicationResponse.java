package br.com.searchjob.jobapplication.dto;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.model.JobApplication;

import java.time.LocalDateTime;

// @formatter:off
public record JobApplicationResponse(

		Long jobId,
		String jobTitle,
		String company,
		ApplicationStatus status,
		LocalDateTime appliedAt,
		String notes,
		LocalDateTime updatedAt

) {

	/** A vaga pode ser nula se ela não existir mais: o título e a empresa saem nulos. */
	public static JobApplicationResponse from(JobApplication application, Job job) {
		return new JobApplicationResponse(application.getJobId(), (job != null) ? job.getTitle() : null,
				(job != null) ? job.getCompany() : null, application.getStatus(), application.getAppliedAt(),
				application.getNotes(), application.getUpdatedAt());
	}

}
// @formatter:on
