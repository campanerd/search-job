package br.com.searchjob.ai.enums;

/**
 * What kind of thing a job requirement is. Only TECHNOLOGY can be compared with the
 * skills of a user; the other kinds stay UNKNOWN unless the user wrote about them.
 */
public enum RequirementKind {

	TECHNOLOGY, EXPERIENCE, LANGUAGE, OTHER

}
