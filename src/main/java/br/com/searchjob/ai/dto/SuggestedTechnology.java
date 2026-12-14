package br.com.searchjob.ai.dto;

import br.com.searchjob.profile.enums.Requirement;

/**
 * A technology the model suggests for a profile. {@code technologyId} is null when the
 * name is not in the {@code technology} table yet (it is only a text suggestion: nothing
 * is created).
 */
public record SuggestedTechnology(String name, Requirement requirement, Long technologyId) {
}
