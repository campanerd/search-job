package br.com.searchjob.user.dto;

import br.com.searchjob.user.enums.Role;
import br.com.searchjob.user.model.User;

import java.time.LocalDateTime;

// @formatter:off
public record UserResponse(

		Long id,
		String name,
		String about,
		Role role,
		LocalDateTime createdAt,
		LocalDateTime updatedAt

) {

	public static UserResponse from(User user) {
		return new UserResponse(user.getId(), user.getName(), user.getAbout(), user.getRole(),
				user.getCreatedAt(), user.getUpdatedAt());
	}

}
// @formatter:on
