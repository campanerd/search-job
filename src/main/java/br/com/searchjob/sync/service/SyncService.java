package br.com.searchjob.sync.service;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.dto.SyncRequest;
import br.com.searchjob.sync.dto.SyncRunResponse;
import br.com.searchjob.sync.dto.SyncStartResponse;
import br.com.searchjob.sync.dto.VerifyRequest;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SyncRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Starts the manual sync. It only checks the request, creates one RUNNING {@link SyncRun}
 * per source and hands the work to the {@link SyncExecutor}; it answers before any
 * request to a source is made. The work itself is in {@link SyncWorker}.
 * <p>
 * Only one sync may be RUNNING at a time. A run that has been RUNNING for longer than
 * {@code sync.abandoned-after} (30 minutes by default) is considered abandoned (the app
 * stopped, for example): it does not block, and it is closed as FAILED here. The open-job
 * check follows the same rules and shares the same limit of one execution at a time.
 */
@Service
public class SyncService {

	private static final Logger log = LoggerFactory.getLogger(SyncService.class);

	private final Map<Source, JobSource> sources = new EnumMap<>(Source.class);

	private final SyncRunRepository runRepository;

	private final SyncFilterBuilder filterBuilder;

	private final SyncWorker worker;

	private final OpenJobVerifier verifier;

	private final SyncExecutor executor;

	private final SyncProperties properties;

	private final Clock clock;

	public SyncService(List<JobSource> jobSources, SyncRunRepository runRepository, SyncFilterBuilder filterBuilder,
			SyncWorker worker, OpenJobVerifier verifier, SyncExecutor executor, SyncProperties properties,
			Clock clock) {
		jobSources.forEach((jobSource) -> this.sources.put(jobSource.source(), jobSource));
		this.runRepository = runRepository;
		this.filterBuilder = filterBuilder;
		this.worker = worker;
		this.verifier = verifier;
		this.executor = executor;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * @throws ResponseStatusException 404 if a profile does not exist; 409 if the source
	 * asked for is disabled or unknown, if no source is enabled, or if a sync is already
	 * running
	 */
	public synchronized SyncStartResponse start(SyncRequest request) {
		Source requested = (request != null) ? request.source() : null;
		List<Long> profileIds = (request != null) ? request.profileIds() : null;

		List<JobSource> toRun = new ArrayList<>();
		List<Source> disabled = new ArrayList<>();
		pickSources(requested, toRun, disabled);
		List<JobFilter> filters = this.filterBuilder.build(profileIds);

		LocalDateTime now = LocalDateTime.now(this.clock);
		requireNothingRunning(now);

		List<SyncRun> runs = new ArrayList<>();
		for (JobSource jobSource : toRun) {
			runs.add(this.runRepository.save(new SyncRun(jobSource.source(), now)));
		}
		// Built before the work is handed over, so the answer always shows RUNNING
		SyncStartResponse response = new SyncStartResponse(runs.stream().map(SyncRunResponse::from).toList(), disabled);
		for (int i = 0; i < runs.size(); i++) {
			Long runId = runs.get(i).getId();
			JobSource jobSource = toRun.get(i);
			this.executor.execute(() -> this.worker.run(runId, jobSource, filters));
		}
		return response;
	}

	/**
	 * Starts the open-job check in the background, like {@link #start}: one RUNNING run
	 * per source that can check jobs, the answer comes before any request is made.
	 * @throws ResponseStatusException 409 if the source asked for is disabled, unknown or
	 * cannot check jobs, if no enabled source can check jobs, or if a sync or check is
	 * already running
	 */
	public synchronized SyncStartResponse startVerification(VerifyRequest request) {
		Source requested = (request != null) ? request.source() : null;
		List<JobSource> toRun = new ArrayList<>();
		List<Source> disabled = new ArrayList<>();
		pickSources(requested, JobSource::supportsOpenCheck, "open-job check", toRun, disabled);

		LocalDateTime now = LocalDateTime.now(this.clock);
		requireNothingRunning(now);

		List<SyncRun> runs = new ArrayList<>();
		for (JobSource jobSource : toRun) {
			runs.add(this.runRepository.save(new SyncRun(jobSource.source(), now)));
		}
		SyncStartResponse response = new SyncStartResponse(runs.stream().map(SyncRunResponse::from).toList(), disabled);
		for (int i = 0; i < runs.size(); i++) {
			Long runId = runs.get(i).getId();
			JobSource jobSource = toRun.get(i);
			this.executor.execute(() -> this.verifier.run(runId, jobSource));
		}
		return response;
	}

	/**
	 * What the daily schedule runs: the same as {@code POST /sync} (every enabled source,
	 * every profile) and then, queued behind it on the same thread, the open-job check of
	 * the sources that can do it. Never throws: with no source enabled or with a sync
	 * already running it only logs.
	 */
	public synchronized void startScheduled() {
		try {
			SyncStartResponse response = start(null);
			log.info("Scheduled sync started: {} run(s), disabled sources: {}", response.runs().size(),
					response.disabledSources());
		}
		catch (ResponseStatusException ex) {
			log.info("Scheduled sync skipped: {}", ex.getReason());
			return;
		}
		catch (RuntimeException ex) {
			log.error("Scheduled sync could not start", ex);
			return;
		}
		List<JobSource> verifiable = this.sources.values()
			.stream()
			.filter((jobSource) -> jobSource.enabled() && jobSource.supportsOpenCheck())
			.toList();
		if (!verifiable.isEmpty()) {
			// Behind the sync on the single sync thread: the runs are created when it is
			// their turn
			this.executor.execute(() -> verifyAfterSync(verifiable));
		}
	}

	private void verifyAfterSync(List<JobSource> verifiable) {
		for (JobSource jobSource : verifiable) {
			try {
				SyncRun run = this.runRepository.save(new SyncRun(jobSource.source(), LocalDateTime.now(this.clock)));
				this.verifier.run(run.getId(), jobSource);
			}
			catch (RuntimeException ex) {
				log.error("Scheduled open-job check of {} failed", jobSource.source(), ex);
			}
		}
	}

	private void requireNothingRunning(LocalDateTime now) {
		closeAbandonedRuns(now);
		if (this.runRepository.existsByStatusAndStartedAtAfter(SyncStatus.RUNNING,
				now.minus(this.properties.abandonedAfter()))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "A sync is already running; wait for it to finish");
		}
	}

	private void pickSources(Source requested, List<JobSource> toRun, List<Source> disabled) {
		pickSources(requested, (jobSource) -> true, "sync", toRun, disabled);
	}

	private void pickSources(Source requested, Predicate<JobSource> capable, String what, List<JobSource> toRun,
			List<Source> disabled) {
		if (requested != null) {
			JobSource jobSource = this.sources.get(requested);
			if (jobSource == null) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Source " + requested + " is not available");
			}
			if (!capable.test(jobSource)) {
				throw new ResponseStatusException(HttpStatus.CONFLICT,
						"Source " + requested + " has no " + what + " (it cannot be asked about one job)");
			}
			if (!jobSource.enabled()) {
				throw new ResponseStatusException(HttpStatus.CONFLICT,
						"Source " + requested + " is disabled; turn it on in the configuration to sync it");
			}
			toRun.add(jobSource);
			return;
		}
		for (JobSource jobSource : this.sources.values()) {
			if (!capable.test(jobSource)) {
				continue;
			}
			if (jobSource.enabled()) {
				toRun.add(jobSource);
			}
			else {
				disabled.add(jobSource.source());
			}
		}
		if (toRun.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "No job source is enabled for the " + what
					+ "; turn one on in the configuration (disabled: " + disabled + ")");
		}
	}

	private void closeAbandonedRuns(LocalDateTime now) {
		LocalDateTime limit = now.minus(this.properties.abandonedAfter());
		for (SyncRun run : this.runRepository.findByStatusAndStartedAtBefore(SyncStatus.RUNNING, limit)) {
			log.warn("Closing sync run {} as abandoned (RUNNING since {})", run.getId(), run.getStartedAt());
			run.fail(now, "Abandoned: it was still running after " + this.properties.abandonedAfter().toMinutes()
					+ " minutes (the app may have stopped)");
			this.runRepository.save(run);
		}
	}

}
