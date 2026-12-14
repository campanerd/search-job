package br.com.searchjob.sync;

import br.com.searchjob.job.model.Job;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a source returned for one search: the jobs (not saved yet) and how many jobs the
 * source says exist for the filter. When the source does not say, the total is the number
 * of items it returned in the page (before discarding invalid ones), not
 * {@code jobs.size()}.
 * <p>
 * {@code technologies} is optional: the names of the technologies the source gave for
 * each job, by {@code externalId}. A job missing from the map has no technologies from
 * this source.
 * <p>
 * {@code truncated} is the source saying that it did not read everything it could have: a
 * single-page source that got a full page, or a source that stopped at its ceiling of
 * pages (or after an error) with more jobs left. The sync uses it to detect overflow: a
 * truncated read in which every job is new may have left older jobs behind.
 * {@code warnings} are short fixed texts for the message of the run (for example "one
 * country could not be read"); they never carry text that came from the source.
 */
public record JobSearchResult(List<Job> jobs, int totalInSource, Map<String, List<String>> technologies,
		boolean truncated, List<String> warnings) {

	public JobSearchResult {
		jobs = (jobs == null) ? List.of() : List.copyOf(jobs);
		technologies = (technologies == null) ? Map.of() : Map.copyOf(technologies);
		warnings = (warnings == null) ? List.of() : List.copyOf(warnings);
	}

	public JobSearchResult(List<Job> jobs, int totalInSource, Map<String, List<String>> technologies) {
		this(jobs, totalInSource, technologies, false, List.of());
	}

	public JobSearchResult(List<Job> jobs, int totalInSource) {
		this(jobs, totalInSource, Map.of());
	}

	public static JobSearchResult empty() {
		return new JobSearchResult(List.of(), 0);
	}

	/** Technology names the source gave for the job; empty when it gave none. */
	public List<String> technologiesOf(Job job) {
		return this.technologies.getOrDefault(job.getExternalId(), List.of());
	}

}
