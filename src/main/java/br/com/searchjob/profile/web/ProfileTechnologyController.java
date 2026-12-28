package br.com.searchjob.profile.web;

import br.com.searchjob.auth.web.CurrentUser;
import br.com.searchjob.profile.dto.ProfileTechnologyRequest;
import br.com.searchjob.profile.dto.ProfileTechnologyResponse;
import br.com.searchjob.profile.repository.ProfileTechnologyCommand;
import br.com.searchjob.profile.repository.ProfileTechnologyQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/profiles/{profileId}/technologies")
@RequiredArgsConstructor
@Tag(name = "Profiles")
public class ProfileTechnologyController {

	private final ProfileTechnologyCommand command;

	private final ProfileTechnologyQuery query;

	@GetMapping
	@Operation(summary = "Get profile technologies",
			description = "Technologies of the profile with their requirement and weight.")
	@ApiResponse(responseCode = "200", description = "Technologies ordered by name (empty if the profile has none)")
	@ApiResponse(responseCode = "404", description = "Profile not found, or it belongs to another user")
	public List<ProfileTechnologyResponse> getProfileTechnologies(@AuthenticationPrincipal Jwt jwt,
			@PathVariable Long profileId) {
		return this.query.listProfileTechnologies(CurrentUser.id(jwt), profileId);
	}

	@PutMapping
	@Operation(summary = "Replace profile technologies",
			description = "The body is the complete list: it replaces the current one and an empty list clears it. "
					+ "A technology is found by name (case-insensitive) or created if it does not exist yet.")
	@ApiResponse(responseCode = "200", description = "Saved technologies ordered by name")
	@ApiResponse(responseCode = "400",
			description = "Blank or too long name, missing or invalid requirement, weight outside 1 to 10 "
					+ "or technology repeated in the list")
	@ApiResponse(responseCode = "404", description = "Profile not found, or it belongs to another user")
	public List<ProfileTechnologyResponse> replaceProfileTechnologies(@AuthenticationPrincipal Jwt jwt,
			@PathVariable Long profileId, @RequestBody @Valid List<@NotNull @Valid ProfileTechnologyRequest> items) {
		return this.command.replaceProfileTechnologies(CurrentUser.id(jwt), profileId, items);
	}

}
