package br.com.searchjob.ai.dto;

import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;

import java.util.List;

/**
 * What the model read in a résumé. Nothing is saved: the user reviews it and creates the
 * profile. A field is null when the résumé does not say.
 */
// @formatter:off
public record ResumeSuggestionResponse(

		Level level,
		Area area,
		WorkMode workMode,
		ContractType contractType,
		List<SuggestedTechnology> technologies,
		String summary

) {

	// the request log (DEBUG) prints the object: never what came from the résumé
	@Override
	public String toString() {
		return "ResumeSuggestionResponse[***]";
	}

}
// @formatter:on
