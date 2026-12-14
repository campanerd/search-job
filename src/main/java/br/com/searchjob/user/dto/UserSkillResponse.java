package br.com.searchjob.user.dto;

import br.com.searchjob.technology.model.Technology;
import br.com.searchjob.user.enums.SkillLevel;
import br.com.searchjob.user.model.UserSkill;

// @formatter:off
public record UserSkillResponse(

		Long technologyId,
		String name,
		SkillLevel level

) {

	public static UserSkillResponse from(UserSkill skill, Technology technology) {
		return new UserSkillResponse(technology.getId(), technology.getName(), skill.getLevel());
	}

}
// @formatter:on
