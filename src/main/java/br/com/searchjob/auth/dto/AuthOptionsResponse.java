package br.com.searchjob.auth.dto;

/**
 * What this server has turned on, so the front only shows what works.
 * {@code googleClientId} is public (the Google button needs it) and null when it is off.
 */
public record AuthOptionsResponse(boolean passwordReset, String googleClientId) {
}
