package br.com.searchjob.auth.web;

import br.com.searchjob.auth.config.AuthProperties;
import br.com.searchjob.auth.dto.CurrentUserResponse;
import br.com.searchjob.auth.dto.LoginRequest;
import br.com.searchjob.auth.dto.RegisterRequest;
import br.com.searchjob.auth.dto.TokenResponse;
import br.com.searchjob.auth.service.AuthService;
import br.com.searchjob.user.repository.UserQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "Auth", description = "Sign up, log in and keep the session")
public class AuthController {

	public static final String REFRESH_COOKIE = "refresh_token";

	private final AuthService service;

	private final UserQuery userQuery;

	private final AuthProperties properties;

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	@SecurityRequirements
	@Operation(summary = "Register",
			description = "Creates an account. The name is unique ignoring case (up to 100 characters); the e-mail is "
					+ "unique ignoring case and stored in lower case; the password has 12 to 72 characters (at most "
					+ "72 bytes) and cannot be the e-mail or the name. It does not log in: call Log in next. "
					+ "Limited to a few accounts per IP in each window (429 with Retry-After).")
	@ApiResponse(responseCode = "201", description = "Account created")
	@ApiResponse(responseCode = "400", description = "Blank or invalid name, e-mail or password")
	@ApiResponse(responseCode = "409", description = "E-mail or name already in use")
	@ApiResponse(responseCode = "429", description = "Too many accounts created from this IP; see Retry-After")
	public CurrentUserResponse register(@RequestBody @Valid RegisterRequest request, HttpServletRequest http) {
		return CurrentUserResponse
			.from(this.service.register(request.name(), request.email(), request.password(), http.getRemoteAddr()));
	}

	@PostMapping("/login")
	@SecurityRequirements
	@Operation(summary = "Log in",
			description = "Answers with a short access token (send it as Authorization: Bearer) and sets the refresh "
					+ "token in an HttpOnly cookie. A wrong e-mail and a wrong password get the same 401. Limited per "
					+ "IP and per account (429 with Retry-After).")
	@ApiResponse(responseCode = "200", description = "Logged in; the refresh token is in the Set-Cookie header")
	@ApiResponse(responseCode = "400", description = "Blank e-mail or password")
	@ApiResponse(responseCode = "401", description = "Invalid e-mail or password")
	@ApiResponse(responseCode = "429", description = "Too many attempts; see Retry-After")
	public ResponseEntity<TokenResponse> login(@RequestBody @Valid LoginRequest request, HttpServletRequest http) {
		return withSession(this.service.login(request.email(), request.password(), http.getRemoteAddr()));
	}

	@PostMapping("/refresh")
	@SecurityRequirements
	@Operation(summary = "Refresh session",
			description = "Trades the refresh token of the cookie for a new access token and a new refresh token (the "
					+ "old one stops working). Reusing an old refresh token logs out every device of that session.")
	@ApiResponse(responseCode = "200", description = "New access token; the new refresh token is in Set-Cookie")
	@ApiResponse(responseCode = "401", description = "Missing, invalid, expired or reused refresh token")
	@ApiResponse(responseCode = "429", description = "Too many attempts; see Retry-After")
	public ResponseEntity<TokenResponse> refresh(
			@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken, HttpServletRequest http) {
		return withSession(this.service.refresh(refreshToken, http.getRemoteAddr()));
	}

	@PostMapping("/logout")
	@SecurityRequirements
	@Operation(summary = "Log out",
			description = "Revokes the refresh token of the cookie and erases the cookie. Always answers 204. The access "
					+ "token in use still works until it expires (at most 15 minutes): the front must drop it.")
	@ApiResponse(responseCode = "204", description = "Logged out")
	public ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
		this.service.logout(refreshToken);
		return ResponseEntity.noContent()
			.header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO).toString())
			.build();
	}

	@GetMapping("/me")
	@Operation(summary = "Get current user", description = "The logged-in user, with the e-mail.")
	@ApiResponse(responseCode = "200", description = "The logged-in user")
	@ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
	public CurrentUserResponse me(@AuthenticationPrincipal Jwt jwt) {
		return CurrentUserResponse.from(this.userQuery.getUser(Long.valueOf(jwt.getSubject())));
	}

	private ResponseEntity<TokenResponse> withSession(AuthService.Session session) {
		ResponseCookie cookie = refreshCookie(session.refreshToken(), this.properties.refreshToken().ttl());
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, cookie.toString())
			.body(TokenResponse.bearer(session.accessToken(), session.expiresIn()));
	}

	// HttpOnly: scripts cannot read it. SameSite=Strict: no CSRF on refresh and logout.
	private ResponseCookie refreshCookie(String value, Duration maxAge) {
		return ResponseCookie.from(REFRESH_COOKIE, value)
			.httpOnly(true)
			.secure(this.properties.refreshToken().cookieSecure())
			.sameSite("Strict")
			.path(this.properties.refreshToken().cookiePath())
			.maxAge(maxAge)
			.build();
	}

}
