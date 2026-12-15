package br.com.searchjob.ai.service;

import br.com.searchjob.common.text.NameMatcher;
import br.com.searchjob.user.dto.UserSkillResponse;

import java.util.List;

/**
 * Everything a user declared: the skills, the technologies of the user's profiles (only
 * REQUIRED and PREFERRED: AVOID is what the user does not want) and the about text. A
 * name is "declared" when it matches one of the skills or technologies, or when the about
 * text mentions it; see {@link NameMatcher}.
 */
public record DeclaredKnowledge(List<UserSkillResponse> skills, List<String> profileTechnologies, String about) {

	public boolean declares(String name) {
		return this.skills.stream().anyMatch((skill) -> NameMatcher.matches(skill.name(), name))
				|| this.profileTechnologies.stream().anyMatch((technology) -> NameMatcher.matches(technology, name))
				|| (this.about != null && NameMatcher.mentions(this.about, name));
	}

}
