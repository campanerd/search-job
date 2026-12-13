package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;

/**
 * A place that publishes job openings. There is one implementation per source and all of
 * them return the same {@link br.com.searchjob.job.model.Job}. Fields a source does not
 * provide stay null.
 */
public interface JobSource {

	/** Which source this is, written in {@code Job.source}. */
	Source source();

	/**
	 * Reads the most recent jobs that match the filter. Only reads, never saves.
	 * @throws JobSourceException if the source cannot be read
	 */
	JobSearchResult fetchLatest(JobFilter filter);

}
