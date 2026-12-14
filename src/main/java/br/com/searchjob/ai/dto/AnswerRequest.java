package br.com.searchjob.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Question of the company form (up to 2000 characters). {@code onlyDeclared} true asks
 * for a draft that claims nothing the user did not declare (default false).
 */
// @formatter:off
public record AnswerRequest(

		@NotBlank @Size(max = 2000)
		String question,

		Boolean onlyDeclared

) {
}
// @formatter:on
