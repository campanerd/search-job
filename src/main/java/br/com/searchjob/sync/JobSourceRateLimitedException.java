package br.com.searchjob.sync;

/**
 * The source answered 429 (too many requests) and waiting was not enough or not allowed.
 * Loops that make many calls (details, open-job check) stop at the first one of these:
 * asking more only makes the limit last longer.
 */
public class JobSourceRateLimitedException extends JobSourceException {

	public JobSourceRateLimitedException(String message) {
		super(message);
	}

}
