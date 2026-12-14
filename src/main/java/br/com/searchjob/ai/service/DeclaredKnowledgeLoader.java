package br.com.searchjob.ai.service;

import br.com.searchjob.profile.dto.ProfileTechnologyResponse;
import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.model.Profile;
import br.com.searchjob.profile.repository.ProfileQuery;
import br.com.searchjob.profile.repository.ProfileTechnologyQuery;
import br.com.searchjob.user.model.User;
import br.com.searchjob.user.repository.UserQuery;
import br.com.searchjob.user.repository.UserSkillQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** Reads what a user declared (see {@link DeclaredKnowledge}). */
@Component
@RequiredArgsConstructor
public class DeclaredKnowledgeLoader {

	private final UserQuery userQuery;

	private final UserSkillQuery userSkillQuery;

	private final ProfileQuery profileQuery;

	private final ProfileTechnologyQuery profileTechnologyQuery;

	/** 404 if the user does not exist. */
	public DeclaredKnowledge load(Long userId) {
		User user = this.userQuery.getUser(userId);
		List<String> profileTechnologies = this.profileQuery.listProfiles(userId)
			.stream()
			.map(Profile::getId)
			.flatMap((profileId) -> this.profileTechnologyQuery.listProfileTechnologies(profileId).stream())
			.filter((technology) -> technology.requirement() != Requirement.AVOID)
			.map(ProfileTechnologyResponse::name)
			.distinct()
			.toList();
		return new DeclaredKnowledge(this.userSkillQuery.listUserSkills(userId), profileTechnologies, user.getAbout());
	}

}
