package br.com.searchjob.jobapplication.dto;

import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// @formatter:off
public record JobApplicationRequest(

		@NotNull
		ApplicationStatus status,

		@Size(max = 5000)
		String notes

) {
}
// @formatter:on
