package br.com.searchjob.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// @formatter:off
public record ResetPasswordRequest(

		@NotBlank @Size(max = 100)
		String token,

		@NotBlank @Size(min = 12, max = 72)
		String password

) {

	@Override
	public String toString() {
		return "ResetPasswordRequest[token=***, password=***]";
	}

}
// @formatter:on
