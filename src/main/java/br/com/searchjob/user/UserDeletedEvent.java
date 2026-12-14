package br.com.searchjob.user;

/**
 * Published inside the transaction that deletes a user. Other domains that keep data of
 * the user (and that {@code user} must not depend on) listen to it and clean up.
 */
public record UserDeletedEvent(Long userId) {
}
