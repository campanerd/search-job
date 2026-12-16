package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;

import java.util.Optional;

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
	 * Why {@link #enabled()} is false, in one sentence that says what to turn on; it goes
	 * in the 409 of a sync asked for this source.
	 */
	default String disabledHint() {
		return "turn it on in the configuration to sync it";
	}

	/**
	 * How many jobs a full page of the source holds. It is only information: the overflow
	 * check does not use it (the source says it in {@link JobSearchResult#truncated()}).
	 */
	int pageSize();

	/**
	 * The filter as this source understands it: what the source ignores is cleared, and
	 * what it reads in more than one way is written in one way only. The sync builds the
	 * key of the search from it, so filters that give the same request share one search
	 * (one download) instead of repeating it, and then sends this same filter to
	 * {@link #fetchLatest}. It must be idempotent. The default keeps the filter as it is.
	 */
	default JobFilter normalize(JobFilter filter) {
		return filter;
	}

	/**
	 * Reads the most recent jobs that match the filter. Only reads, never saves.
	 * @throws JobSourceDisabledException if the source is turned off
	 * @throws JobSourceException if the source cannot be read
	 */
	JobSearchResult fetchLatest(JobFilter filter);

	/**
	 * Whether {@link #fetchDetails} works for this source. Sources whose list already
	 * brings everything they have (Himalayas, API BR, ITJobs.pt, freehire) keep the
	 * default (no).
	 */
	default boolean supportsDetails() {
		return false;
	}

	/**
	 * Reads the detail (and the technologies) of one job already saved. Only reads, never
	 * saves. Empty means the source has nothing more to say about the job.
	 * @throws JobSourceDisabledException if the source is turned off
	 * @throws JobSourceRateLimitedException if the source says "too many requests" and
	 * waiting was not enough
	 * @throws JobSourceException if the source cannot be read
	 */
	default Optional<JobDetails> fetchDetails(Job job) {
		return Optional.empty();
	}

	/**
	 * Whether {@link #isOpen} works for this source. Only Meu Padrinho has it for now;
	 * the other sources have no way to ask about one job (a job that leaves their list is
	 * not deactivated by the check).
	 */
	default boolean supportsOpenCheck() {
		return false;
	}

	/**
	 * Asks the source whether one job is still open. Only reads, never saves. Empty means
	 * the source could not say.
	 * @throws JobSourceDisabledException if the source is turned off
	 * @throws JobSourceRateLimitedException if the source says "too many requests" and
	 * waiting was not enough
	 * @throws JobSourceException if the source cannot be read
	 */
	default Optional<Boolean> isOpen(Job job) {
		return Optional.empty();
	}

}
