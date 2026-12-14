package br.com.searchjob.ai.dto;

import br.com.searchjob.profile.enums.Area;
import br.com.searchjob.profile.enums.ContractType;
import br.com.searchjob.profile.enums.Level;
import br.com.searchjob.profile.enums.WorkMode;

import java.util.List;

/**
 * Filters the model suggests from the text "what I am looking for". Nothing is saved: the
 * user confirms and saves them in the profile. A field is null when the text does not
 * say.
 */
// @formatter:off
public record ProfileSuggestionResponse(

		Level level,
		Area area,
		WorkMode workMode,
		ContractType contractType,
		List<SuggestedTechnology> technologies

) {
}
// @formatter:on
