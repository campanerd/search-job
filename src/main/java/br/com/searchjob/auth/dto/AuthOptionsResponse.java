package br.com.searchjob.auth.dto;

/** What this server has turned on, so the front only shows what works. */
public record AuthOptionsResponse(boolean passwordReset) {
}
