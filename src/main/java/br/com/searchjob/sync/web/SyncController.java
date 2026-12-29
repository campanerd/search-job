package br.com.searchjob.sync.web;

import br.com.searchjob.common.PageResponse;
import br.com.searchjob.config.OpenApiConfig;
import br.com.searchjob.sync.dto.SyncRequest;
import br.com.searchjob.sync.dto.SyncRunResponse;
import br.com.searchjob.sync.dto.SyncStartResponse;
import br.com.searchjob.sync.dto.VerifyRequest;
import br.com.searchjob.sync.repository.SyncRunQuery;
import br.com.searchjob.sync.service.SyncService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/sync")
@RequiredArgsConstructor
@Tag(name = "Sync", description = "Fetch the newest jobs from the sources and store the new ones")
public class SyncController {

	private final SyncService service;

	private final SyncRunQuery query;

	@PostMapping
	@ResponseStatus(HttpStatus.ACCEPTED)
	@Operation(summary = "Start sync",
			description = "Starts a sync in the background and answers right away (202) with one run per source "
					+ "(status RUNNING); follow it with Get sync run by id. Needs the service token in the X-Sync-Token header or the login of a DEV or ADMIN user (a USER gets 403). For each profile it asks the source "
					+ "for the newest jobs, one search per REQUIRED technology (the term) or one with no term, "
					+ "and stores only the jobs that do not exist yet. The body is optional: source limits the "
					+ "sync to one source, profileIds to some profiles (default: all enabled sources and all "
					+ "profiles). Disabled sources are skipped and listed in disabledSources. Only one sync runs "
					+ "at a time (a new one gets 409 while one is queued or running); runs left RUNNING by an app "
					+ "that stopped are closed as FAILED when the app starts. For sources that have job details "
					+ "(Meu Padrinho) it also fetches the description and technologies of the active jobs that "
					+ "have none yet, up to sync.max-details-per-run; the message of the run says how many.")
	@ApiResponse(responseCode = "202", description = "Sync started; runs hold the ids to follow")
	@ApiResponse(responseCode = "400", description = "Invalid source or profile ids")
	@ApiResponse(responseCode = "404", description = "Some of the profiles does not exist")
	@ApiResponse(responseCode = "409",
			description = "A sync is already running, the source asked for is disabled, or no source is enabled")
	@ApiResponse(responseCode = "401", description = "Neither a valid X-Sync-Token nor a login")
	@ApiResponse(responseCode = "403", description = "Logged in as a USER, without the DEV or ADMIN role")
	@SecurityRequirement(name = OpenApiConfig.SYNC_TOKEN)
	@SecurityRequirement(name = OpenApiConfig.BEARER)
	public SyncStartResponse startSync(@RequestBody(required = false) @Valid SyncRequest request) {
		return this.service.start(request);
	}

	@PostMapping("/verify")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@Operation(summary = "Start open-job check",
			description = "Starts, in the background, a check of whether jobs are still open and answers right "
					+ "away (202) with one run per source (status RUNNING); follow it with Get sync run by id. "
					+ "Needs the service token in the X-Sync-Token header or the login of a DEV or ADMIN user (a USER gets 403). It asks the source about the active jobs somebody saved, applied to or is interviewing for "
					+ "(SAVED, APPLIED, INTERVIEW) and about the recent jobs (sync.verify.recent-days) that match "
					+ "some profile, up to sync.max-verifications-per-run per source. A job the source says is "
					+ "closed becomes inactive (deactivatedCount); the message of the run says it is an open-job "
					+ "check. Only Meu Padrinho can be checked; the other sources are not asked. The body is "
					+ "optional: source limits the check to one source. Disabled sources are skipped and listed "
					+ "in disabledSources.")
	@ApiResponse(responseCode = "202", description = "Check started; runs hold the ids to follow")
	@ApiResponse(responseCode = "400", description = "Invalid source")
	@ApiResponse(responseCode = "409",
			description = "A sync or check is already running, the source asked for is disabled or cannot be "
					+ "checked, or no enabled source can be checked")
	@ApiResponse(responseCode = "401", description = "Neither a valid X-Sync-Token nor a login")
	@ApiResponse(responseCode = "403", description = "Logged in as a USER, without the DEV or ADMIN role")
	@SecurityRequirement(name = OpenApiConfig.SYNC_TOKEN)
	@SecurityRequirement(name = OpenApiConfig.BEARER)
	public SyncStartResponse startVerification(@RequestBody(required = false) VerifyRequest request) {
		return this.service.startVerification(request);
	}

	@GetMapping("/runs")
	@Operation(summary = "List sync runs",
			description = "Paginated list of the runs, newest first. A run is RUNNING, SUCCEEDED or FAILED; "
					+ "overflow is true when every job read was new and the source has more, so older jobs may have been "
					+ "left behind (see message).")
	@ApiResponse(responseCode = "200", description = "Page of runs (items is empty if there are none)")
	@ApiResponse(responseCode = "400", description = "Negative page, or size outside 1 to 100")
	public PageResponse<SyncRunResponse> listRuns(@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return PageResponse.from(this.query.listRuns(page, size).map(SyncRunResponse::from));
	}

	@GetMapping("/runs/{id}")
	@Operation(summary = "Get sync run by id")
	@ApiResponse(responseCode = "200", description = "Run found")
	@ApiResponse(responseCode = "404", description = "Run not found")
	public SyncRunResponse getRun(@PathVariable Long id) {
		return SyncRunResponse.from(this.query.getRun(id));
	}

}
