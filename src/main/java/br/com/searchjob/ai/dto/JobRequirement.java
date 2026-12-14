package br.com.searchjob.ai.dto;

import br.com.searchjob.ai.enums.RequirementKind;

/**
 * A requirement the model found in a job posting. This is also the format stored in
 * {@code job_analysis.requirements}.
 */
public record JobRequirement(String name, RequirementKind kind, boolean required) {
}
