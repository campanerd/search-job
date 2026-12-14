package br.com.searchjob.ai.dto;

import br.com.searchjob.ai.model.ApplicationAnswer;

import java.time.LocalDateTime;
import java.util.List;

/**
 * A saved draft. {@code undeclaredClaims} lists what the draft says that the user did not
 * declare (skills, profile technologies or the about text): the user must confirm each
 * one before sending the answer.
 */
// @formatter:off
public record AnswerResponse(

		Long id,
		Long userId,
		Long jobId,
		String question,
		String answer,
		List<String> undeclaredClaims,
		LocalDateTime createdAt

) {

	public static AnswerResponse from(ApplicationAnswer answer, List<String> undeclaredClaims) {
		return new AnswerResponse(answer.getId(), answer.getUserId(), answer.getJobId(), answer.getQuestion(),
				answer.getAnswer(), undeclaredClaims, answer.getCreatedAt());
	}

}
// @formatter:on
