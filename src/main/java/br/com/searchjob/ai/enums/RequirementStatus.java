package br.com.searchjob.ai.enums;

/**
 * How a requirement stands for a user: HAVE = the user declared a skill with that name;
 * MISSING = a technology the user did not declare; UNKNOWN = not a technology, so there
 * is nothing to compare it with.
 */
public enum RequirementStatus {

	HAVE, MISSING, UNKNOWN

}
