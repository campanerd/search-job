package br.com.searchjob.auth.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;

/** The rules of a new password that the size limits of the request do not cover. */
final class PasswordPolicy {

	// BCrypt ignores everything after this
	static final int MAX_BYTES = 72;

	private PasswordPolicy() {
	}

	static boolean tooLong(String password) {
		return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
	}

	static void check(String password, String email, String name) {
		if (tooLong(password)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password longer than 72 bytes");
		}
		if (password.equalsIgnoreCase(email) || password.equalsIgnoreCase(name)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must not be the e-mail or the name");
		}
	}

}
