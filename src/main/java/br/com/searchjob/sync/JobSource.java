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
	 * Whether the source may be called at all. A source that is off is never called by
	 * the sync (it is reported as disabled); {@link #fetchLatest} also refuses to run.
	 */
	default boolean enabled() {
		return true;
	}

	/**
	 * How many jobs a full page of the source holds. The sync uses it to detect overflow:
	 * a full page in which every job is new may have left older jobs behind.
	 */
	int pageSize();

	/**
	 * Reads the most recent jobs that match the filter. Only reads, never saves.
	 * @throws JobSourceDisabledException if the source is turned off
	 * @throws JobSourceException if the source cannot be read
	 */
	JobSearchResult fetchLatest(JobFilter filter);

}
