package br.com.searchjob.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** {@code credential}: the ID token the Google button gives to the page. */
public record GoogleLoginRequest(@NotBlank @Size(max = 4096) String credential) {

	@Override
	public String toString() {
		return "GoogleLoginRequest[credential=***]";
	}

}
