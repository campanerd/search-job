package br.com.searchjob.ai.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Requirements of a job compared with a user. {@code cached} is true when the list came
 * from {@code job_analysis} (no call to the model was made).
 */
// @formatter:off
public record JobAnalysisResponse(

		Long jobId,
		String model,
		LocalDateTime analyzedAt,
		boolean cached,
		Counts counts,
		List<RequirementMatch> requirements

) {

	public record Counts(int have, int missing, int unknown) {
	}

}
// @formatter:on
