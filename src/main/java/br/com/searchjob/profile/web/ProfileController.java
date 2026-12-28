package br.com.searchjob.profile.web;

import br.com.searchjob.auth.web.CurrentUser;
import br.com.searchjob.profile.dto.ProfileRequest;
import br.com.searchjob.profile.dto.ProfileResponse;
import br.com.searchjob.profile.repository.ProfileCommand;
import br.com.searchjob.profile.repository.ProfileQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/profiles")
@RequiredArgsConstructor
@Tag(name = "Profiles", description = "Search profile registration")
public class ProfileController {

	private final ProfileCommand command;

	private final ProfileQuery query;

	@PostMapping
	@Operation(summary = "Create profile",
			description = "The profile belongs to the logged-in user. The intent text (what the user is "
					+ "looking for) is optional; a blank text is stored as empty.")
	@ApiResponse(responseCode = "201", description = "Profile created")
	@ApiResponse(responseCode = "400",
			description = "Blank name, invalid value, negative minimum salary "
					+ "or intent longer than 4000 characters")
	@ApiResponse(responseCode = "409", description = "The user already has a profile with this name (case-insensitive)")
	public ResponseEntity<ProfileResponse> createProfile(@AuthenticationPrincipal Jwt jwt,
			@RequestBody @Valid ProfileRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED)
			.body(ProfileResponse.from(this.command.createProfile(CurrentUser.id(jwt), request)));
	}

	@GetMapping
	@Operation(summary = "List profiles", description = "Lists only the profiles of the logged-in user.")
	@ApiResponse(responseCode = "200", description = "Profiles ordered by id (empty if the user has none)")
	public List<ProfileResponse> listProfiles(@AuthenticationPrincipal Jwt jwt) {
		return this.query.listProfiles(CurrentUser.id(jwt)).stream().map(ProfileResponse::from).toList();
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get profile by id")
	@ApiResponse(responseCode = "200", description = "Profile found")
	@ApiResponse(responseCode = "404", description = "Profile not found, or it belongs to another user")
	public ProfileResponse getProfile(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
		return ProfileResponse.from(this.query.getProfile(CurrentUser.id(jwt), id));
	}

	@PutMapping("/{id}")
	@Operation(summary = "Update profile", description = "Replaces the name and the filters. The intent text is "
			+ "replaced only when it is sent: leaving it out keeps the current text and a blank text clears it.")
	@ApiResponse(responseCode = "200", description = "Profile updated")
	@ApiResponse(responseCode = "400",
			description = "Blank name, invalid value, negative minimum salary or intent longer than 4000 characters")
	@ApiResponse(responseCode = "404", description = "Profile not found, or it belongs to another user")
	@ApiResponse(responseCode = "409",
			description = "The user already has another profile with this name (case-insensitive)")
	public ProfileResponse updateProfile(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
			@RequestBody @Valid ProfileRequest request) {
		return ProfileResponse.from(this.command.updateProfile(CurrentUser.id(jwt), id, request));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete profile")
	@ApiResponse(responseCode = "204", description = "Profile deleted")
	@ApiResponse(responseCode = "404", description = "Profile not found, or it belongs to another user")
	public void deleteProfile(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
		this.command.deleteProfile(CurrentUser.id(jwt), id);
	}

}
