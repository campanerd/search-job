package br.com.searchjob.auth.web;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The id of the logged-in user, read from the access token. The decoder already checked
 * that the subject is numeric, so the controllers never take a user id from the request.
 */
public final class CurrentUser {

	private CurrentUser() {
	}

	public static Long id(Jwt jwt) {
		return Long.valueOf(jwt.getSubject());
	}

}
