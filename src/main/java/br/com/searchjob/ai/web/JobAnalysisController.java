package br.com.searchjob.ai.web;

import br.com.searchjob.ai.dto.JobAnalysisResponse;
import br.com.searchjob.ai.service.JobAnalysisService;
import br.com.searchjob.auth.web.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/jobs/{jobId}/analysis")
@RequiredArgsConstructor
@Tag(name = "AI", description = "Features that use a language model; off until AI_API_KEY is set")
public class JobAnalysisController {

	private final JobAnalysisService service;

	@PostMapping
	@Operation(summary = "Analyze job requirements",
			description = "The model reads the job description and the technologies the source gave and lists the "
					+ "requirements (name, kind TECHNOLOGY, EXPERIENCE, LANGUAGE or OTHER, required). The list is saved "
					+ "per job and reused; refresh=true asks the model again. Every call compares the list with the "
					+ "skills of the user: each requirement is HAVE (with the level of the skill), MISSING (a technology "
					+ "the user has no skill for) or UNKNOWN (not a technology). "
					+ "Error messages are in Portuguese, in the detail field.")
	@ApiResponse(responseCode = "200",
			description = "Requirements compared with the user (cached tells if the model was called)")
	@ApiResponse(responseCode = "404", description = "Job not found")
	@ApiResponse(responseCode = "422", description = "The job has neither description nor technologies")
	@ApiResponse(responseCode = "429",
			description = "Daily limit of AI requests reached (of the app, or of a user with the USER role), or "
					+ "the provider refused for too many requests")
	@ApiResponse(responseCode = "502", description = "The provider failed or answered something unusable")
	@ApiResponse(responseCode = "503", description = "The AI is off (no AI_API_KEY or ai.enabled=false)")
	public JobAnalysisResponse analyzeJob(@AuthenticationPrincipal Jwt jwt, @PathVariable Long jobId,
			@RequestParam(defaultValue = "false") boolean refresh) {
		return this.service.analyze(jobId, CurrentUser.id(jwt), refresh);
	}

	@GetMapping
	@Operation(summary = "Get job analysis",
			description = "Returns the saved analysis of the job compared with the skills of the user, without calling "
					+ "the model (it works with the AI off).")
	@ApiResponse(responseCode = "200", description = "Saved analysis compared with the user")
	@ApiResponse(responseCode = "404", description = "Job not found, or the job was not analysed yet")
	public JobAnalysisResponse getJobAnalysis(@AuthenticationPrincipal Jwt jwt, @PathVariable Long jobId) {
		return this.service.get(jobId, CurrentUser.id(jwt));
	}

}
