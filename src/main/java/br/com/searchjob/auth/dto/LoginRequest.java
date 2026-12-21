package br.com.searchjob.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// @formatter:off
public record LoginRequest(

		@NotBlank @Size(max = 254)
		String email,

		// no password rules here: a wrong password gets the same answer as a wrong e-mail
		@NotBlank @Size(max = 200)
		String password

) {

	@Override
	public String toString() {
		return "LoginRequest[email=" + this.email + ", password=***]";
	}

}
// @formatter:on
