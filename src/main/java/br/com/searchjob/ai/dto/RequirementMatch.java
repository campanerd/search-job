package br.com.searchjob.ai.dto;

import br.com.searchjob.ai.enums.RequirementKind;
import br.com.searchjob.ai.enums.RequirementStatus;
import br.com.searchjob.user.enums.SkillLevel;

/**
 * A job requirement compared with the skills of a user. {@code level} is filled only when
 * the status is HAVE (it is the level of the skill).
 */
// @formatter:off
public record RequirementMatch(

		String name,
		RequirementKind kind,
		boolean required,
		RequirementStatus status,
		SkillLevel level

) {
}
// @formatter:on
