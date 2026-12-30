package br.com.searchjob.sync.service;

import br.com.searchjob.ai.service.JobTechnologyEnricher;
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
import br.com.searchjob.sync.apibr.ApiBrTitlePass;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Does the work of one {@link SyncRun} on one source. It runs in the sync thread and is
 * not transactional: the requests to the source happen with no transaction open (the
 * Hikari pool has one connection), and each write is a short transaction of its own (see
 * {@link SyncJobWriter}).
 * <p>
 * For each distinct search (source plus filter as the source understands it, see
 * {@link JobSource#normalize}, by {@link SearchKeys}) it reads the latest jobs, saves
 * only the jobs that do not exist yet, refreshes the ones that do, and records when the
 * search ran. A failure of the source ends the run as FAILED (the counters of what was
 * done stay) and never touches the runs of the other sources.
 */
@Component
@RequiredArgsConstructor
public class SyncWorker {

	private static final Logger log = LoggerFactory.getLogger(SyncWorker.class);

	/**
	 * The pass over the jobs already saved (see {@link #linkPendingDescriptions}): at
	 * most this many blocks of this many jobs per run.
	 */
	static final int PENDING_BLOCK_SIZE = 200;

	static final int PENDING_MAX_BLOCKS = 10;

	private final SyncRunRepository runRepository;

	private final SearchRepository searchRepository;

	private final JobRepository jobRepository;

	private final SyncJobWriter writer;

	private final DescriptionTechnologyLinker linker;

	private final ApiBrTitlePass titlePass;

	private final JobTechnologyEnricher enricher;

	private final SyncProperties properties;

	private final Clock clock;

	/**
	 * Runs the work of one source, without the AI step: that one is of the whole
	 * execution, not of one source (see the other {@code run}).
	 */
	public void run(Long runId, JobSource source, List<JobFilter> filters) {
		run(runId, source, filters, false);
	}

	/**
	 * @param enrichWithAi whether this run ends with the AI step (see
	 * {@link #enrichWithAi}). The step is not about one source: it reads the jobs of all
	 * of them. So when one execution of the sync has several runs (one per source), only
	 * the last one does it, and the limit {@code sync.ai-enrichment.max-per-run} is of
	 * the execution and not of each source.
	 */
	public void run(Long runId, JobSource source, List<JobFilter> filters, boolean enrichWithAi) {
		Counters counters = new Counters();
		String failure = null;
		try {
			execute(source, filters, counters);
			fetchDetails(source, counters);
			linkPendingDescriptions(counters);
			readPendingTitles(counters);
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
		if (enrichWithAi) {
			// Outside the try: the AI step reads jobs already saved, so a failure of this
			// source does not make it less useful (and it never makes the run fail)
			enrichWithAi(counters);
		}
		finish(runId, counters, failure);
	}

	private void execute(JobSource source, List<JobFilter> filters, Counters counters) {
		// Profiles whose filters give the same request to this source share one search:
		// the filter is first reduced to what the source understands
		Map<String, JobFilter> distinct = new LinkedHashMap<>();
		for (JobFilter filter : filters) {
			JobFilter effective = source.normalize(filter);
			distinct.putIfAbsent(SearchKeys.of(source.source(), effective), effective);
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
			process(result, counters);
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
					// The description is new: read it even if an earlier reading marked
					// the job
					readDescription(job.getId(), true, counters);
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

	/**
	 * Saves the new jobs and refreshes the known ones. A job that already went through an
	 * earlier search of the same run (two profiles with different terms often find the
	 * same job) is not written again and is not counted again: {@code added},
	 * {@code updated} and {@code deactivated} count each job once per run. {@code read}
	 * counts what the searches returned, so such a job counts there once per search.
	 * <p>
	 * To know that, the run keeps the {@code externalId} of every job it handled (a map
	 * of a few thousand short strings at most, {@code sync.max-searches-per-run} times
	 * the pages of a search; it is dropped when the run ends), so it costs no extra
	 * query.
	 * <p>
	 * Overflow: the source says the read was cut short
	 * ({@link JobSearchResult#truncated}) and every job of it was new (one that was new
	 * earlier in this run counts as new), so older jobs may have stayed behind.
	 */
	private void process(JobSearchResult result, Counters counters) {
		LocalDateTime now = LocalDateTime.now(this.clock);
		int fresh = 0;
		for (Job job : result.jobs()) {
			Boolean addedInThisRun = counters.handled.get(job.getExternalId());
			if (addedInThisRun != null) {
				if (addedInThisRun) {
					fresh++;
				}
				continue;
			}
			List<String> technologies = result.technologies().get(job.getExternalId());
			Optional<Job> existing = this.jobRepository.findBySourceAndExternalId(job.getSource(), job.getExternalId());
			if (existing.isPresent()) {
				Long existingId = existing.get().getId();
				boolean deactivated = this.writer.markSeen(existingId, now, job.isActive(), technologies);
				readDescription(existingId, false, counters);
				counters.handled.put(job.getExternalId(), false);
				counters.updated++;
				if (deactivated) {
					counters.deactivated++;
				}
			}
			else {
				Long savedId = this.writer.saveNew(job, technologies);
				readDescription(savedId, false, counters);
				counters.handled.put(job.getExternalId(), true);
				counters.added++;
				fresh++;
			}
		}
		counters.read += result.jobs().size();
		counters.warnings.addAll(result.warnings());
		if (result.truncated() && !result.jobs().isEmpty() && fresh == result.jobs().size()) {
			counters.overflowSearches++;
		}
	}

	/**
	 * Reads the technologies in the description of a job that was just written (a short
	 * transaction of its own, after the write one; see
	 * {@link DescriptionTechnologyLinker}). It does nothing if the source brought
	 * technologies or the job has no description, and a failure is logged, never raised.
	 */
	private void readDescription(Long jobId, boolean force, Counters counters) {
		if (this.linker.linkJob(jobId, force)) {
			counters.textLinkedJobs++;
		}
	}

	/**
	 * At the end of a run, reads the descriptions of the jobs already saved: active, with
	 * description, no technology and not yet read (jobs saved before this feature, or
	 * whose description came by another way). A reading is marked even when it finds
	 * nothing, so the jobs leave the queue and the pass ends; the cap per run keeps a
	 * first run on a big database from taking too long (the rest goes in the next runs).
	 */
	private void linkPendingDescriptions(Counters counters) {
		try {
			counters.textLinkedJobs += this.linker.linkPending(PENDING_BLOCK_SIZE, PENDING_MAX_BLOCKS);
		}
		catch (RuntimeException ex) {
			log.warn("Could not read the descriptions of the saved jobs: {}", ex.toString());
		}
	}

	/**
	 * Like {@link #linkPendingDescriptions}, for the level and the work mode of the API
	 * BR jobs already saved (see {@link ApiBrTitlePass}). A failure never makes the run
	 * fail.
	 */
	private void readPendingTitles(Counters counters) {
		try {
			counters.titleFilledJobs = this.titlePass.fillPending();
		}
		catch (RuntimeException ex) {
			log.warn("Could not read the titles of the saved API BR jobs: {}", ex.toString());
		}
	}

	/**
	 * Last step of the run, only when {@code sync.ai-enrichment.enabled} is true: the AI
	 * reads the text of the recent jobs of interest that still have no technology (see
	 * {@link JobTechnologyEnricher}). It never fails the run: if the AI is off or
	 * refuses, the message of the run says it stopped.
	 */
	private void enrichWithAi(Counters counters) {
		SyncProperties.AiEnrichment settings = this.properties.aiEnrichment();
		if (!settings.enabled()) {
			return;
		}
		try {
			counters.aiResult = this.enricher.enrich(settings.maxPerRun(), settings.maxAgeDays());
		}
		catch (RuntimeException ex) {
			log.warn("Could not read the technologies of the jobs with the AI: {}", ex.toString());
			counters.aiResult = new JobTechnologyEnricher.Result(0, 0, 0,
					"an unexpected error (see the application log)");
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
		if (counters.textLinkedJobs > 0) {
			parts.add("Technologies read from descriptions: " + counters.textLinkedJobs + " job(s)");
		}
		if (counters.titleFilledJobs > 0) {
			parts.add("Level or work mode read from titles: " + counters.titleFilledJobs + " saved job(s)");
		}
		JobTechnologyEnricher.Result ai = counters.aiResult;
		if (ai != null && ai.jobsLinked() > 0) {
			parts.add("Technologies read by the AI: " + ai.jobsLinked() + " job(s)");
		}
		if (ai != null && ai.failures() > 0) {
			parts.add("AI answers that could not be used: " + ai.failures() + " job(s)");
		}
		if (ai != null && ai.stopped() != null) {
			parts.add("AI technology reading stopped: " + ai.stopped());
		}
		if (counters.overflowSearches > 0) {
			parts.add("Overflow in " + counters.overflowSearches
					+ " search(es): every job read was new and the source has more, so older jobs may have been left behind");
		}
		parts.addAll(counters.warnings);
		return String.join(". ", parts) + ".";
	}

	private static final class Counters {

		int searches;

		int skippedSearches;

		boolean noSearches;

		int overflowSearches;

		/**
		 * The jobs handled in this run, by externalId: true if the job was new. See
		 * {@code process}.
		 */
		final Map<String, Boolean> handled = new HashMap<>();

		/** Warnings the sources gave, each once. */
		final Set<String> warnings = new LinkedHashSet<>();

		int read;

		int added;

		int updated;

		int deactivated;

		int detailsFetched;

		/** Jobs that got technologies from their description (new, known or old ones). */
		int textLinkedJobs;

		/** Saved API BR jobs that got the level or the work mode from their title. */
		int titleFilledJobs;

		/** What the AI step did; null if it did not run. */
		JobTechnologyEnricher.Result aiResult;

		int detailsFailed;

		boolean detailsRateLimited;

		boolean detailsLimitReached;

		boolean detailsAttempted() {
			return this.detailsFetched > 0 || this.detailsFailed > 0 || this.detailsLimitReached;
		}

	}

}
