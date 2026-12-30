package br.com.searchjob.profile.web;

import br.com.searchjob.auth.web.CurrentUser;
import br.com.searchjob.common.PageResponse;
import br.com.searchjob.profile.dto.ProfileJobMatchResponse;
import br.com.searchjob.profile.enums.JobSort;
import br.com.searchjob.profile.repository.ProfileJobSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/profiles/{profileId}/jobs")
@RequiredArgsConstructor
@Tag(name = "Profiles")
public class ProfileJobController {

	private final ProfileJobSearch search;

	@GetMapping
	@Operation(summary = "Search jobs for a profile",
			description = "Active jobs that match the profile. sort=SCORE (default) puts the best first "
					+ "(score, known technologies, newest, id); sort=NEWEST orders by publication date "
					+ "(no date last), then score and id. Filled profile filters (level, area, workMode, "
					+ "contractType, city, state, minSalary) drop jobs that do not match; a job with no data for a filter stays and "
					+ "the field is listed in unknownFields. REQUIRED technologies drop jobs that lack them, "
					+ "AVOID drops jobs that have them, PREFERRED adds its weight to the score. A job with "
					+ "no technologies stored is kept (technologiesKnown=false, no points). Jobs with the same "
					+ "title and company are grouped in one item, always shown by the best one "
					+ "(duplicates, duplicateJobIds).")
	@ApiResponse(responseCode = "200", description = "Page of matches (items is empty if none match)")
	@ApiResponse(responseCode = "400", description = "Negative page, size outside 1 to 100, or unknown sort")
	@ApiResponse(responseCode = "404", description = "Profile not found, or it belongs to another user")
	public PageResponse<ProfileJobMatchResponse> searchJobs(@AuthenticationPrincipal Jwt jwt,
			@PathVariable Long profileId, @RequestParam(defaultValue = "SCORE") JobSort sort,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return this.search.search(CurrentUser.id(jwt), profileId, sort, page, size);
	}

}
