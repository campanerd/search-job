package br.com.searchjob.auth.service;

import br.com.searchjob.auth.repository.RefreshTokenRepository;
import br.com.searchjob.user.enums.Role;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * What an ADMIN does with the users. The role in the access token may be up to 15 minutes
 * old, so every action checks the role of the ADMIN in the database again.
 */
@Service
@RequiredArgsConstructor
public class UserRoleService {

	private static final Logger log = LoggerFactory.getLogger(UserRoleService.class);

	private final UserRepository users;

	private final RefreshTokenRepository refreshTokens;

	private final Clock clock;

	@Transactional(readOnly = true)
	public Page<User> list(Long adminId, int page, int size) {
		requireAdmin(this.users.findById(adminId).orElse(null));
		return this.users
			.findAll(PageRequest.of(page, size, Sort.by(Sort.Order.asc("name").ignoreCase(), Sort.Order.asc("id"))));
	}

	/**
	 * Changes the role and logs the user out everywhere. Nobody changes their own role,
	 * so there is always an ADMIN left; both rows are locked, so two ADMINs cannot demote
	 * each other at the same time.
	 */
	@Transactional
	public User changeRole(Long adminId, Long userId, Role role) {
		List<User> locked = this.users.findByIdInOrderById(List.of(adminId, userId));
		requireAdmin(find(locked, adminId));
		if (Objects.equals(adminId, userId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "You cannot change your own role");
		}
		User user = find(locked, userId);
		if (user == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User " + userId + " not found");
		}
		if (user.getRole() != role) {
			log.info("User {} changed the role of user {} from {} to {}", adminId, userId, user.getRole(), role);
			user.changeRole(role);
			this.refreshTokens.revokeAll(userId, LocalDateTime.now(this.clock));
		}
		return user;
	}

	private static User find(List<User> users, Long id) {
		return users.stream().filter((user) -> user.getId().equals(id)).findFirst().orElse(null);
	}

	private static void requireAdmin(User user) {
		if (user == null || user.getRole() != Role.ADMIN) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an ADMIN can do this");
		}
	}

}
