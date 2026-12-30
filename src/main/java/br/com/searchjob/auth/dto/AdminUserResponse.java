package br.com.searchjob.auth.dto;

import br.com.searchjob.user.enums.Role;
import br.com.searchjob.user.model.User;

import java.time.LocalDateTime;

/** A user as the ADMIN sees it. The e-mail is null for users created before login. */
public record AdminUserResponse(Long id, String name, String email, Role role, LocalDateTime createdAt) {

	public static AdminUserResponse from(User user) {
		return new AdminUserResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(),
				user.getCreatedAt());
	}

}
