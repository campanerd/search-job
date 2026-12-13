package br.com.searchjob.profile.dto;

import br.com.searchjob.profile.enums.Requirement;
import br.com.searchjob.profile.model.ProfileTechnology;
import br.com.searchjob.technology.model.Technology;

// @formatter:off
public record ProfileTechnologyResponse(

		Long technologyId,
		String name,
		Requirement requirement,
		int weight

) {

	public static ProfileTechnologyResponse from(ProfileTechnology profileTechnology, Technology technology) {
		return new ProfileTechnologyResponse(technology.getId(), technology.getName(),
				profileTechnology.getRequirement(), profileTechnology.getWeight());
	}

}
// @formatter:on
