package br.com.searchjob.user.web;

import br.com.searchjob.user.dto.UserSkillRequest;
import br.com.searchjob.user.dto.UserSkillResponse;
import br.com.searchjob.user.repository.UserSkillCommand;
import br.com.searchjob.user.repository.UserSkillQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/users/{userId}/skills")
@RequiredArgsConstructor
@Tag(name = "Users")
public class UserSkillController {

	/** Máximo de habilidades por usuário numa chamada. */
	public static final int MAX_SKILLS = 200;

	private final UserSkillCommand command;

	private final UserSkillQuery query;

	@GetMapping
	@Operation(summary = "Get user skills",
			description = "Technologies the user says to know, with the level (STUDYING, BASIC, INTERMEDIATE or ADVANCED).")
	@ApiResponse(responseCode = "200", description = "Skills ordered by technology name (empty if the user has none)")
	@ApiResponse(responseCode = "404", description = "User not found")
	public List<UserSkillResponse> getUserSkills(@PathVariable Long userId) {
		return this.query.listUserSkills(userId);
	}

	@PutMapping
	@Operation(summary = "Replace user skills",
			description = "The body is the complete list: it replaces the current one and an empty list clears it. "
					+ "A technology is found by name (case-insensitive) or created if it does not exist yet. "
					+ "At most 200 items.")
	@ApiResponse(responseCode = "200", description = "Saved skills ordered by technology name")
	@ApiResponse(responseCode = "400",
			description = "Blank or too long name, missing or invalid level, technology repeated in the list "
					+ "or more than 200 items")
	@ApiResponse(responseCode = "404", description = "User not found")
	public List<UserSkillResponse> replaceUserSkills(@PathVariable Long userId,
			@RequestBody @Valid @Size(max = MAX_SKILLS) List<@NotNull @Valid UserSkillRequest> items) {
		return this.command.replaceUserSkills(userId, items);
	}

}
