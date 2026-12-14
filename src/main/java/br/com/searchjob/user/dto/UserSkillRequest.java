package br.com.searchjob.user.dto;

import br.com.searchjob.user.enums.SkillLevel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// @formatter:off
public record UserSkillRequest(

		@NotBlank @Size(max = 100)
		String name,

		@NotNull
		SkillLevel level

) {
}
// @formatter:on
