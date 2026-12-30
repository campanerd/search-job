package br.com.searchjob.auth.web;

import br.com.searchjob.auth.dto.AuthOptionsResponse;
import br.com.searchjob.auth.dto.ForgotPasswordRequest;
import br.com.searchjob.auth.dto.ResetPasswordRequest;
import br.com.searchjob.auth.service.GoogleTokenVerifier;
import br.com.searchjob.auth.service.PasswordResetMailer;
import br.com.searchjob.auth.service.PasswordResetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "Auth")
public class PasswordResetController {

	private final PasswordResetService service;

	private final PasswordResetMailer mailer;

	private final GoogleTokenVerifier google;

	@GetMapping("/options")
	@SecurityRequirements
	@Operation(summary = "Get login options",
			description = "What this server has turned on, so the login screen only shows what works.")
	@ApiResponse(responseCode = "200", description = "The options")
	public AuthOptionsResponse options() {
		return new AuthOptionsResponse(this.mailer.enabled(), this.google.clientId());
	}

	@PostMapping("/forgot-password")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@SecurityRequirements
	@Operation(summary = "Forgot password",
			description = "Sends a link to choose a new password, if the e-mail has an account. The answer is always "
					+ "the same, so it does not tell who has an account. The link works once and for a short time; a "
					+ "new one replaces the previous. Limited per IP and per e-mail (429 with Retry-After).")
	@ApiResponse(responseCode = "202", description = "Accepted, whether the e-mail has an account or not")
	@ApiResponse(responseCode = "400", description = "Blank or invalid e-mail")
	@ApiResponse(responseCode = "429", description = "Too many requests; see Retry-After")
	@ApiResponse(responseCode = "503", description = "This server has no e-mail configured")
	public void forgotPassword(@RequestBody @Valid ForgotPasswordRequest request, HttpServletRequest http) {
		this.service.request(request.email(), http.getRemoteAddr());
	}

	@PostMapping("/reset-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@SecurityRequirements
	@Operation(summary = "Reset password",
			description = "Changes the password with the token of the e-mail link and ends every session of the user. It "
					+ "does not log in: call Log in next. The password follows the rules of Register.")
	@ApiResponse(responseCode = "204", description = "Password changed")
	@ApiResponse(responseCode = "400", description = "Invalid, used or expired link, or invalid password")
	@ApiResponse(responseCode = "429", description = "Too many attempts; see Retry-After")
	public void resetPassword(@RequestBody @Valid ResetPasswordRequest request, HttpServletRequest http) {
		this.service.reset(request.token(), request.password(), http.getRemoteAddr());
	}

}
