package br.com.searchjob.sync;

/**
 * The source is turned off by configuration, so no request was made to it.
 */
public class JobSourceDisabledException extends JobSourceException {

	public JobSourceDisabledException(String message) {
		super(message);
	}

}
