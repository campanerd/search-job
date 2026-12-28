package br.com.searchjob.jobapplication.web;

import br.com.searchjob.auth.web.CurrentUser;
import br.com.searchjob.jobapplication.dto.JobApplicationRequest;
import br.com.searchjob.jobapplication.dto.JobApplicationResponse;
import br.com.searchjob.jobapplication.enums.ApplicationStatus;
import br.com.searchjob.jobapplication.repository.JobApplicationCommand;
import br.com.searchjob.jobapplication.repository.JobApplicationQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@RestController
@RequestMapping("/users/me/applications")
@RequiredArgsConstructor
@Tag(name = "Applications", description = "What each user did with each job (saved, applied, interview...)")
public class JobApplicationController {

	private final JobApplicationCommand command;

	private final JobApplicationQuery query;

	@GetMapping
	@Operation(summary = "List applications",
			description = "Applications of the logged-in user, most recently updated first, with the job title and company. "
					+ "The optional status filters the list.")
	@ApiResponse(responseCode = "200", description = "Applications (empty if the user has none)")
	@ApiResponse(responseCode = "400", description = "Invalid status")
	public List<JobApplicationResponse> listApplications(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(required = false) ApplicationStatus status) {
		return this.query.listApplications(CurrentUser.id(jwt), status);
	}

	@PutMapping("/{jobId}")
	@Operation(summary = "Save application",
			description = "Creates the application of the logged-in user to the job or updates the existing one. "
					+ "The body replaces the status and the notes (missing notes clear them). "
					+ "applied_at is filled the first time the status becomes APPLIED and never changes.")
	@ApiResponse(responseCode = "200", description = "Application saved")
	@ApiResponse(responseCode = "400", description = "Missing or invalid status or notes longer than 5000 characters")
	@ApiResponse(responseCode = "404", description = "Job not found")
	public JobApplicationResponse saveApplication(@AuthenticationPrincipal Jwt jwt, @PathVariable Long jobId,
			@RequestBody @Valid JobApplicationRequest request) {
		return this.command.saveApplication(CurrentUser.id(jwt), jobId, request);
	}

	@DeleteMapping("/{jobId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete application")
	@ApiResponse(responseCode = "204", description = "Application deleted")
	@ApiResponse(responseCode = "404", description = "Application not found")
	public void deleteApplication(@AuthenticationPrincipal Jwt jwt, @PathVariable Long jobId) {
		this.command.deleteApplication(CurrentUser.id(jwt), jobId);
	}

}
