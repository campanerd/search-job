package br.com.searchjob.technology.dto;

import br.com.searchjob.technology.model.Technology;

// @formatter:off
public record TechnologyResponse(

		Long id,
		String name

) {

	public static TechnologyResponse from(Technology technology) {
		return new TechnologyResponse(technology.getId(), technology.getName());
	}

}
// @formatter:on
