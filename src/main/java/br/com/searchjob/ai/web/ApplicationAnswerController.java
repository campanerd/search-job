package br.com.searchjob.ai.web;

import br.com.searchjob.ai.dto.AnswerRequest;
import br.com.searchjob.ai.dto.AnswerResponse;
import br.com.searchjob.ai.service.ApplicationAnswerService;
import br.com.searchjob.auth.web.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@RestController
@RequestMapping("/users/me/jobs/{jobId}/answers")
@RequiredArgsConstructor
@Tag(name = "AI")
public class ApplicationAnswerController {

	private final ApplicationAnswerService service;

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create application answer",
			description = "Writes a draft of the answer to a question of the company form, using the skills, the about "
					+ "text and the profile technologies of the user, and the job. By default the draft adapts to "
					+ "what the job asks for, as if the candidate knew it; undeclaredClaims lists what the draft says that "
					+ "the user did not declare (skills, technologies of the profiles, about text), to be confirmed before "
					+ "sending. onlyDeclared=true asks for a draft that claims nothing undeclared. The draft is saved in "
					+ "the history (at most ai.max-answers-per-job, 20 by default, per user and job). Nothing is sent to the company. "
					+ "Error messages are in Portuguese, in the detail field.")
	@ApiResponse(responseCode = "201", description = "Draft saved")
	@ApiResponse(responseCode = "400", description = "Blank question or longer than 2000 characters")
	@ApiResponse(responseCode = "404", description = "Job not found")
	@ApiResponse(responseCode = "409", description = "The user already has the maximum of drafts for this job")
	@ApiResponse(responseCode = "429",
			description = "Daily limit of AI requests reached (of the app, or of a user with the USER role), or "
					+ "the provider refused for too many requests")
	@ApiResponse(responseCode = "502", description = "The provider failed or answered something unusable")
	@ApiResponse(responseCode = "503", description = "The AI is off (no AI_API_KEY or ai.enabled=false)")
	public AnswerResponse createAnswer(@AuthenticationPrincipal Jwt jwt, @PathVariable Long jobId,
			@RequestBody @Valid AnswerRequest request) {
		return this.service.createAnswer(CurrentUser.id(jwt), jobId, request);
	}

	@GetMapping
	@Operation(summary = "List application answers",
			description = "History of the drafts of the user for the job, newest first.")
	@ApiResponse(responseCode = "200", description = "Drafts (empty if there are none)")
	@ApiResponse(responseCode = "404", description = "Job not found")
	public List<AnswerResponse> listAnswers(@AuthenticationPrincipal Jwt jwt, @PathVariable Long jobId) {
		return this.service.list(CurrentUser.id(jwt), jobId);
	}

	@DeleteMapping("/{answerId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete application answer")
	@ApiResponse(responseCode = "204", description = "Draft deleted")
	@ApiResponse(responseCode = "404", description = "Job or draft (of the logged-in user and the job) not found")
	public void deleteAnswer(@AuthenticationPrincipal Jwt jwt, @PathVariable Long jobId, @PathVariable Long answerId) {
		this.service.delete(CurrentUser.id(jwt), jobId, answerId);
	}

}
