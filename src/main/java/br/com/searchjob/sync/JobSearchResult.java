package br.com.searchjob.sync;

import br.com.searchjob.job.model.Job;

import java.util.List;

/**
 * What a source returned for one search: the jobs (not saved yet) and how many jobs the
 * source says exist for the filter. When the source does not say, the total is the number
 * of items it returned in the page (before discarding invalid ones), not
 * {@code jobs.size()}.
 */
public record JobSearchResult(List<Job> jobs, int totalInSource) {

	public JobSearchResult {
		jobs = (jobs == null) ? List.of() : List.copyOf(jobs);
	}

	public static JobSearchResult empty() {
		return new JobSearchResult(List.of(), 0);
	}

}
