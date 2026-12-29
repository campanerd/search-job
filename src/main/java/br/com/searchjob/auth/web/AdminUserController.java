package br.com.searchjob.auth.web;

import br.com.searchjob.auth.dto.AdminUserResponse;
import br.com.searchjob.auth.dto.RoleRequest;
import br.com.searchjob.auth.service.UserRoleService;
import br.com.searchjob.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/users")
@RequiredArgsConstructor
@Tag(name = "Admin", description = "What only an ADMIN can do")
public class AdminUserController {

	private final UserRoleService service;

	@GetMapping
	@Operation(summary = "List users", description = "Paginated list of the users, by name. Only for an ADMIN.")
	@ApiResponse(responseCode = "200", description = "Page of users")
	@ApiResponse(responseCode = "400", description = "Negative page, or size outside 1 to 100")
	@ApiResponse(responseCode = "403", description = "The logged-in user is not an ADMIN")
	public PageResponse<AdminUserResponse> listUsers(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return PageResponse.from(this.service.list(CurrentUser.id(jwt), page, size).map(AdminUserResponse::from));
	}

	@PutMapping("/{id}/role")
	@Operation(summary = "Change user role",
			description = "Sets the role of another user: USER, DEV or ADMIN. The sessions of that user end, so the "
					+ "new role is worth at the next login; an access token in use still carries the old role until "
					+ "it expires (at most 15 minutes). Only for an ADMIN.")
	@ApiResponse(responseCode = "200", description = "The user with the new role")
	@ApiResponse(responseCode = "400", description = "Missing or unknown role")
	@ApiResponse(responseCode = "403", description = "The logged-in user is not an ADMIN")
	@ApiResponse(responseCode = "404", description = "User not found")
	@ApiResponse(responseCode = "409", description = "An ADMIN cannot change their own role")
	public AdminUserResponse changeRole(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
			@RequestBody @Valid RoleRequest request) {
		return AdminUserResponse.from(this.service.changeRole(CurrentUser.id(jwt), id, request.role()));
	}

}
