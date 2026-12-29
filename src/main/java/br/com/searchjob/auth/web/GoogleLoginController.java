package br.com.searchjob.auth.web;

import br.com.searchjob.auth.dto.GoogleLoginRequest;
import br.com.searchjob.auth.dto.GoogleLoginResponse;
import br.com.searchjob.auth.service.AuthService;
import br.com.searchjob.auth.service.GoogleLoginService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "Auth")
public class GoogleLoginController {

	private final GoogleLoginService service;

	private final RefreshCookie refreshCookie;

	@PostMapping("/google")
	@SecurityRequirements
	@Operation(summary = "Log in with Google",
			description = "Checks the ID token of the Google button and answers like Log in (access token in the body, "
					+ "refresh token in the cookie). The first time, it creates the account or links the one with the "
					+ "same e-mail. If that account had a password and nobody had proved to own the e-mail, the "
					+ "password stops working (passwordRemoved is true).")
	@ApiResponse(responseCode = "200", description = "Logged in; the refresh token is in the Set-Cookie header")
	@ApiResponse(responseCode = "400", description = "Blank or too long credential")
	@ApiResponse(responseCode = "401", description = "The token is not from Google, not for this app or expired")
	@ApiResponse(responseCode = "409",
			description = "The e-mail already has an account and Google does not run that mailbox: use the password")
	@ApiResponse(responseCode = "429", description = "Too many attempts; see Retry-After")
	@ApiResponse(responseCode = "503", description = "Google login is off, or Google could not be reached")
	public ResponseEntity<GoogleLoginResponse> loginWithGoogle(@RequestBody @Valid GoogleLoginRequest request,
			HttpServletRequest http) {
		GoogleLoginService.GoogleSession login = this.service.login(request.credential(), http.getRemoteAddr());
		AuthService.Session session = login.session();
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, this.refreshCookie.with(session.refreshToken()))
			.body(new GoogleLoginResponse(session.accessToken(), "Bearer", session.expiresIn(),
					login.passwordRemoved()));
	}

}
