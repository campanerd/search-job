package br.com.searchjob.auth.dto;

import br.com.searchjob.user.enums.Role;
import br.com.searchjob.user.model.User;

import java.time.LocalDateTime;

/**
 * The logged-in user, with the e-mail. Only the owner sees it: the user lists never show
 * e-mails.
 */
public record CurrentUserResponse(Long id, String name, String email, Role role, LocalDateTime createdAt) {

	public static CurrentUserResponse from(User user) {
		return new CurrentUserResponse(user.getId(), user.getName(), user.getEmail(), user.getRole(),
				user.getCreatedAt());
	}

}
