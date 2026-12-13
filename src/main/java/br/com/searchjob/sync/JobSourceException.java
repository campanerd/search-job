package br.com.searchjob.sync;

/**
 * A job source could not be read (network error, error status, rate limit that did not go
 * away, unreadable response).
 */
public class JobSourceException extends RuntimeException {

	public JobSourceException(String message) {
		super(message);
	}

	public JobSourceException(String message, Throwable cause) {
		super(message, cause);
	}

}
