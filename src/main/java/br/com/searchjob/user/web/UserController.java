package br.com.searchjob.user.web;

import br.com.searchjob.auth.web.CurrentUser;
import br.com.searchjob.user.dto.UserRequest;
import br.com.searchjob.user.dto.UserResponse;
import br.com.searchjob.user.repository.UserCommand;
import br.com.searchjob.user.repository.UserQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * Each person only reaches their own data, so there is no list of users and no user id in
 * the routes: new users sign up in {@code /auth/register}.
 */
@RestController
@RequestMapping("/users/me")
@RequiredArgsConstructor
@Tag(name = "Users", description = "The logged-in user")
public class UserController {

	private final UserCommand command;

	private final UserQuery query;

	@GetMapping
	@Operation(summary = "Get current user")
	@ApiResponse(responseCode = "200", description = "User found")
	@ApiResponse(responseCode = "404", description = "The user of the token no longer exists")
	public UserResponse getUser(@AuthenticationPrincipal Jwt jwt) {
		return UserResponse.from(this.query.getUser(CurrentUser.id(jwt)));
	}

	@PutMapping
	@Operation(summary = "Update current user",
			description = "Replaces the name of the user. The about text is replaced only when it is sent: "
					+ "leaving it out keeps the current text and a blank text clears it.")
	@ApiResponse(responseCode = "200", description = "User updated")
	@ApiResponse(responseCode = "400",
			description = "Blank name or longer than 100 characters, or about longer than 4000 characters")
	@ApiResponse(responseCode = "404", description = "The user of the token no longer exists")
	@ApiResponse(responseCode = "409", description = "Another user already has this name (case-insensitive)")
	public UserResponse updateUser(@AuthenticationPrincipal Jwt jwt, @RequestBody @Valid UserRequest request) {
		return UserResponse.from(this.command.updateUser(CurrentUser.id(jwt), request.name(), request.about()));
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete current user")
	@ApiResponse(responseCode = "204",
			description = "User deleted (the skills and the saved AI answer drafts of the user are deleted with it)")
	@ApiResponse(responseCode = "404", description = "The user of the token no longer exists")
	@ApiResponse(responseCode = "409", description = "The user still has profiles or applications")
	public void deleteUser(@AuthenticationPrincipal Jwt jwt) {
		this.command.deleteUser(CurrentUser.id(jwt));
	}

}
