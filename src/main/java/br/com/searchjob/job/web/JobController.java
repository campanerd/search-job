package br.com.searchjob.job.web;

import br.com.searchjob.common.PageResponse;
import br.com.searchjob.job.dto.JobDetailResponse;
import br.com.searchjob.job.dto.JobListFilter;
import br.com.searchjob.job.dto.JobResponse;
import br.com.searchjob.job.repository.JobQuery;
import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/jobs")
@RequiredArgsConstructor
@Tag(name = "Jobs", description = "Job postings stored in the database (read only; they come from the sync)")
public class JobController {

	private final JobQuery query;

	@GetMapping
	@Operation(summary = "List jobs",
			description = "Paginated list, newest first (jobs without a publication date come last). "
					+ "Only active jobs unless active=false. Every filter is optional; enum values are upper case. "
					+ "The title filter is a case-insensitive part of the title "
					+ "(accents are compared as typed: SQLite only ignores case of ASCII letters).")
	@ApiResponse(responseCode = "200", description = "Page of jobs (items is empty if none match)")
	@ApiResponse(responseCode = "400",
			description = "Invalid enum value or boolean, negative page, or size outside 1 to 100")
	public PageResponse<JobResponse> listJobs(@RequestParam(required = false) Level level,
			@RequestParam(required = false) Area area, @RequestParam(required = false) WorkMode workMode,
			@RequestParam(required = false) ContractType contractType, @RequestParam(required = false) String title,
			@RequestParam(defaultValue = "true") boolean active, @RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		JobListFilter filter = new JobListFilter(level, area, workMode, contractType, title, active);
		return PageResponse.from(this.query.listJobs(filter, page, size).map(JobResponse::from));
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get job by id",
			description = "Returns the job with its technologies (sorted by name) and the link to the job on the "
					+ "source website (siteLink; null if it cannot be built).")
	@ApiResponse(responseCode = "200", description = "Job found")
	@ApiResponse(responseCode = "404", description = "Job not found")
	public JobDetailResponse getJob(@PathVariable Long id) {
		return this.query.getJobDetail(id);
	}

}
