package br.com.searchjob.profile.dto;

import br.com.searchjob.profile.enums.Requirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// @formatter:off
public record ProfileTechnologyRequest(

		@NotBlank @Size(max = 100)
		String name,

		@NotNull
		Requirement requirement,

		@Min(1) @Max(10)
		Integer weight

) {
}
// @formatter:on
