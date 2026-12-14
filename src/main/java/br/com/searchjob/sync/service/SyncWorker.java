package br.com.searchjob.sync.service;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobQuery;
import br.com.searchjob.job.repository.JobRepository;
import br.com.searchjob.sync.JobDetails;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSearchResult;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.JobSourceException;
import br.com.searchjob.sync.JobSourceRateLimitedException;
import br.com.searchjob.sync.SearchKeys;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.Search;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SearchRepository;
import br.com.searchjob.sync.repository.SyncRunRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Does the work of one {@link SyncRun} on one source. It runs in the sync thread and is
 * not transactional: the requests to the source happen with no transaction open (the
 * Hikari pool has one connection), and each write is a short transaction of its own (see
 * {@link SyncJobWriter}).
 * <p>
 * For each distinct search (source plus filter, by {@link SearchKeys}) it reads the first
 * page, saves only the jobs that do not exist yet, refreshes the ones that do, and
 * records when the search ran. A failure of the source ends the run as FAILED (the
 * counters of what was done stay) and never touches the runs of the other sources.
 */
@Component
@RequiredArgsConstructor
public class SyncWorker {

	private static final Logger log = LoggerFactory.getLogger(SyncWorker.class);

	private final SyncRunRepository runRepository;

	private final SearchRepository searchRepository;

	private final JobRepository jobRepository;

	private final SyncJobWriter writer;

	private final SyncProperties properties;

	private final Clock clock;

	public void run(Long runId, JobSource source, List<JobFilter> filters) {
		Counters counters = new Counters();
		String failure = null;
		try {
			execute(source, filters, counters);
			fetchDetails(source, counters);
		}
		catch (JobSourceDisabledException ex) {
			failure = "Source is disabled: " + ex.getMessage();
		}
		catch (JobSourceException ex) {
			failure = "Source failed: " + ex.getMessage();
		}
		catch (RuntimeException ex) {
			log.error("Sync run {} failed unexpectedly", runId, ex);
			failure = "Unexpected error while syncing (see the application log)";
		}
		finish(runId, counters, failure);
	}

	private void execute(JobSource source, List<JobFilter> filters, Counters counters) {
		// Profiles with the same filter share one search
		Map<String, JobFilter> distinct = new LinkedHashMap<>();
		for (JobFilter filter : filters) {
			distinct.putIfAbsent(SearchKeys.of(source.source(), filter), filter);
		}
		int limit = this.properties.maxSearchesPerRun();
		counters.skippedSearches = Math.max(0, distinct.size() - limit);
		counters.noSearches = distinct.isEmpty();
		for (Map.Entry<String, JobFilter> entry : distinct.entrySet()) {
			if (counters.searches >= limit) {
				break;
			}
			// No transaction is open here: the call to the source can be slow
			JobSearchResult result = source.fetchLatest(entry.getValue());
			counters.searches++;
			process(source, result, counters);
			recordSearch(entry.getKey());
		}
	}

	/**
	 * Fetches the detail and technologies of active jobs of the source that have no
	 * description yet, newest first, up to {@code sync.max-details-per-run}. Calls go one
	 * at a time (the source keeps its own interval). A detail that fails is counted and
	 * the loop goes on; a rate limit that did not go away stops it (more calls only make
	 * the limit last longer). No transaction is open during the calls.
	 */
	private void fetchDetails(JobSource source, Counters counters) {
		if (!source.supportsDetails()) {
			return;
		}
		int limit = this.properties.maxDetailsPerRun();
		// One more than the limit, only to know whether some job stays for the next run
		List<Job> pending = this.jobRepository.findBySourceAndActiveTrueAndDescriptionIsNull(source.source(),
				PageRequest.of(0, limit + 1, JobQuery.PUBLISHED_NEWEST_FIRST));
		counters.detailsLimitReached = pending.size() > limit;
		for (Job job : pending.subList(0, Math.min(limit, pending.size()))) {
			try {
				Optional<JobDetails> details = source.fetchDetails(job);
				if (details.isPresent() && this.writer.applyDetails(job.getId(), details.get())) {
					counters.detailsFetched++;
				}
			}
			catch (JobSourceDisabledException ex) {
				throw ex;
			}
			catch (JobSourceRateLimitedException ex) {
				counters.detailsFailed++;
				counters.detailsRateLimited = true;
				log.warn("Details stopped: {}", ex.getMessage());
				return;
			}
			catch (RuntimeException ex) {
				counters.detailsFailed++;
				log.warn("Could not fetch the detail of job {}: {}", job.getId(), ex.toString());
			}
		}
	}

	private void process(JobSource source, JobSearchResult result, Counters counters) {
		LocalDateTime now = LocalDateTime.now(this.clock);
		int fresh = 0;
		for (Job job : result.jobs()) {
			List<String> technologies = result.technologies().get(job.getExternalId());
			Optional<Job> existing = this.jobRepository.findBySourceAndExternalId(job.getSource(), job.getExternalId());
			if (existing.isPresent()) {
				boolean deactivated = this.writer.markSeen(existing.get().getId(), now, job.isActive(), technologies);
				counters.updated++;
				if (deactivated) {
					counters.deactivated++;
				}
			}
			else {
				this.writer.saveNew(job, technologies);
				counters.added++;
				fresh++;
			}
		}
		counters.read += result.jobs().size();
		// Every job new in a full page: older jobs may have stayed behind
		if (!result.jobs().isEmpty() && fresh == result.jobs().size() && result.jobs().size() >= source.pageSize()) {
			counters.overflowSearches++;
		}
	}

	private void recordSearch(String key) {
		Search search = this.searchRepository.findByQueryKey(key).orElseGet(() -> new Search(key));
		search.markRun(LocalDateTime.now(this.clock));
		this.searchRepository.save(search);
	}

	private void finish(Long runId, Counters counters, String failure) {
		SyncRun run = this.runRepository.findById(runId).orElse(null);
		if (run == null || run.getStatus() != SyncStatus.RUNNING) {
			// Deleted, or already closed as abandoned while this one was still working
			log.warn("Sync run {} was not RUNNING when it finished; result not recorded", runId);
			return;
		}
		LocalDateTime now = LocalDateTime.now(this.clock);
		boolean overflow = counters.overflowSearches > 0;
		if (failure != null) {
			run.fail(now, counters.read, counters.added, counters.updated, counters.deactivated, overflow,
					failure + ". " + notes(counters));
		}
		else {
			run.succeed(now, counters.read, counters.added, counters.updated, counters.deactivated, overflow,
					notes(counters));
		}
		this.runRepository.save(run);
	}

	/** The text that goes after the main message: searches made and warnings. */
	private String notes(Counters counters) {
		List<String> parts = new ArrayList<>();
		if (counters.noSearches) {
			parts.add("No profile to search");
		}
		else {
			parts.add("Searches made: " + counters.searches);
		}
		if (counters.skippedSearches > 0) {
			parts.add("Search limit reached (" + this.properties.maxSearchesPerRun() + "), " + counters.skippedSearches
					+ " search(es) skipped");
		}
		if (counters.detailsAttempted()) {
			parts.add("Details fetched: " + counters.detailsFetched);
		}
		if (counters.detailsFailed > 0) {
			parts.add("Details failed: " + counters.detailsFailed);
		}
		if (counters.detailsRateLimited) {
			parts.add("Details stopped: the source is rate limiting");
		}
		if (counters.detailsLimitReached) {
			parts.add("Details limit reached (" + this.properties.maxDetailsPerRun()
					+ "), the rest waits for the next run");
		}
		if (counters.overflowSearches > 0) {
			parts.add("Overflow in " + counters.overflowSearches
					+ " search(es): every job of a full page was new, so older jobs may have been left behind");
		}
		return String.join(". ", parts) + ".";
	}

	private static final class Counters {

		int searches;

		int skippedSearches;

		boolean noSearches;

		int overflowSearches;

		int read;

		int added;

		int updated;

		int deactivated;

		int detailsFetched;

		int detailsFailed;

		boolean detailsRateLimited;

		boolean detailsLimitReached;

		boolean detailsAttempted() {
			return this.detailsFetched > 0 || this.detailsFailed > 0 || this.detailsLimitReached;
		}

	}

}
