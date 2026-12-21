package br.com.searchjob.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// @formatter:off
public record RegisterRequest(

		@NotBlank @Size(max = 100)
		String name,

		@NotBlank @Email @Size(max = 254)
		String email,

		// 72 is the most BCrypt reads; the service also checks it in bytes (accents use 2)
		@NotBlank @Size(min = 12, max = 72)
		String password

) {

	@Override
	public String toString() {
		return "RegisterRequest[name=" + this.name + ", email=" + this.email + ", password=***]";
	}

}
// @formatter:on
