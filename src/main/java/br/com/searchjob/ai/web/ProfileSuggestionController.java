package br.com.searchjob.ai.web;

import br.com.searchjob.ai.dto.ProfileSuggestionResponse;
import br.com.searchjob.ai.service.ProfileSuggestionService;
import br.com.searchjob.auth.web.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/profiles/{profileId}/ai")
@RequiredArgsConstructor
@Tag(name = "AI")
public class ProfileSuggestionController {

	private final ProfileSuggestionService service;

	@PostMapping("/suggest")
	@Operation(summary = "Suggest profile filters",
			description = "The model reads the text \"what I am looking for\" of the profile (and the about text of the "
					+ "owner) and suggests level, area, work mode, contract type and technologies "
					+ "(REQUIRED, PREFERRED or AVOID). It only suggests: nothing is saved and no technology is created; "
					+ "a technology that is not in the database comes back with technologyId null. "
					+ "Error messages are in Portuguese, in the detail field.")
	@ApiResponse(responseCode = "200", description = "Suggestions (a field is null when the text does not say)")
	@ApiResponse(responseCode = "404", description = "Profile not found, or it belongs to another user")
	@ApiResponse(responseCode = "422", description = "The profile has no \"what I am looking for\" text")
	@ApiResponse(responseCode = "429",
			description = "Daily limit of AI requests reached (of the app, or of a user with the USER role), or "
					+ "the provider refused for too many requests")
	@ApiResponse(responseCode = "502", description = "The provider failed or answered something unusable")
	@ApiResponse(responseCode = "503", description = "The AI is off (no AI_API_KEY or ai.enabled=false)")
	public ProfileSuggestionResponse suggestProfile(@AuthenticationPrincipal Jwt jwt, @PathVariable Long profileId) {
		return this.service.suggest(CurrentUser.id(jwt), profileId);
	}

}
