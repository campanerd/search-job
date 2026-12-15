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
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * Starts the manual sync. It only checks the request, creates one RUNNING {@link SyncRun}
 * per source and hands the work to the {@link SyncExecutor}; it answers before any
 * request to a source is made. The work itself is in {@link SyncWorker}.
 * <p>
 * Only one sync may be queued or running at a time, and that lock is in memory: it is
 * {@link SyncExecutor#busy()}. So a run that is waiting in the queue behind another one
 * is never taken for abandoned, however long it waits. What the database says is only
 * used for what the memory cannot know:
 * <ul>
 * <li>when the app starts, every run still RUNNING is a leftover of the previous
 * execution and is closed as FAILED ({@link #closeInterruptedRuns()});</li>
 * <li>with nothing running in this app, a RUNNING run older than
 * {@code sync.abandoned-after} (30 minutes by default) is abandoned (for example, left by
 * another copy of the app): it does not block and it is closed as FAILED here; a younger
 * one still blocks.</li>
 * </ul>
 * The {@code startedAt} of a run is moved to the moment its work begins. The open-job
 * check follows the same rules and shares the same limit of one execution at a time.
 */
@Service
public class SyncService {

	private static final Logger log = LoggerFactory.getLogger(SyncService.class);

	private static final String ALREADY_RUNNING = "A sync is already running; wait for it to finish";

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
	 * When the app is ready, nothing of an earlier execution can still be working, so any
	 * run that is still RUNNING was cut short by the restart: it is closed as FAILED.
	 */
	@EventListener(ApplicationReadyEvent.class)
	public synchronized void closeInterruptedRuns() {
		LocalDateTime now = LocalDateTime.now(this.clock);
		for (SyncRun run : this.runRepository.findByStatus(SyncStatus.RUNNING)) {
			log.warn("Closing sync run {} as interrupted (RUNNING since {}, the app was restarted)", run.getId(),
					run.getStartedAt());
			run.fail(now, "Interrupted: the app was restarted while this run was in progress");
			this.runRepository.save(run);
		}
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

		List<SyncRun> runs = createRuns(toRun, now);
		// Built before the work is handed over, so the answer always shows RUNNING
		SyncStartResponse response = new SyncStartResponse(runs.stream().map(SyncRunResponse::from).toList(), disabled);
		// Only the last run of the execution ends with the AI step (see SyncWorker#run)
		JobSource last = toRun.get(toRun.size() - 1);
		handOver(runs, toRun, (runId, jobSource) -> this.worker.run(runId, jobSource, filters, jobSource == last));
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

		List<SyncRun> runs = createRuns(toRun, now);
		SyncStartResponse response = new SyncStartResponse(runs.stream().map(SyncRunResponse::from).toList(), disabled);
		handOver(runs, toRun, this.verifier::run);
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
			try {
				this.executor.execute(() -> verifyAfterSync(verifiable));
			}
			catch (RuntimeException ex) {
				log.error("Scheduled open-job check could not be queued", ex);
			}
		}
	}

	private void verifyAfterSync(List<JobSource> verifiable) {
		for (JobSource jobSource : verifiable) {
			Long runId = null;
			try {
				runId = this.runRepository.save(new SyncRun(jobSource.source(), LocalDateTime.now(this.clock))).getId();
				this.verifier.run(runId, jobSource);
			}
			catch (RuntimeException ex) {
				log.error("Scheduled open-job check of {} failed", jobSource.source(), ex);
				if (runId != null) {
					closeRun(runId, "Unexpected error while checking (see the application log)");
				}
			}
		}
	}

	private List<SyncRun> createRuns(List<JobSource> toRun, LocalDateTime now) {
		List<SyncRun> runs = new ArrayList<>();
		for (JobSource jobSource : toRun) {
			runs.add(this.runRepository.save(new SyncRun(jobSource.source(), now)));
		}
		return runs;
	}

	/**
	 * Queues the work of each run. If the executor refuses one, that run and the ones
	 * after it are closed as FAILED (they would stay RUNNING for good otherwise).
	 */
	private void handOver(List<SyncRun> runs, List<JobSource> toRun, BiConsumer<Long, JobSource> work) {
		for (int i = 0; i < runs.size(); i++) {
			Long runId = runs.get(i).getId();
			JobSource jobSource = toRun.get(i);
			try {
				this.executor.execute(() -> runTracked(runId, () -> work.accept(runId, jobSource)));
			}
			catch (RuntimeException ex) {
				log.error("Could not queue the work of sync run {}", runId, ex);
				for (int j = i; j < runs.size(); j++) {
					closeRun(runs.get(j).getId(), "Could not be queued (see the application log)");
				}
				throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
						"Could not start the work (see the application log)");
			}
		}
	}

	/**
	 * Runs on the sync thread: records the real start and, if the work lets an exception
	 * out (the worker already catches its own, so this is the recording of the result
	 * that failed), closes the run as FAILED instead of leaving it RUNNING.
	 */
	private void runTracked(Long runId, Runnable work) {
		try {
			markStarted(runId);
			work.run();
		}
		catch (RuntimeException ex) {
			log.error("Sync run {} ended with an error", runId, ex);
			closeRun(runId, "Unexpected error while running (see the application log)");
		}
	}

	private void markStarted(Long runId) {
		this.runRepository.findById(runId).ifPresent((run) -> {
			if (run.getStatus() == SyncStatus.RUNNING) {
				run.markStarted(LocalDateTime.now(this.clock));
				this.runRepository.save(run);
			}
		});
	}

	/** Closes the run as FAILED if it is still RUNNING; never throws. */
	private void closeRun(Long runId, String message) {
		try {
			this.runRepository.findById(runId).ifPresent((run) -> {
				if (run.getStatus() == SyncStatus.RUNNING) {
					run.fail(LocalDateTime.now(this.clock), message);
					this.runRepository.save(run);
				}
			});
		}
		catch (RuntimeException ex) {
			log.error("Could not close sync run {} as failed", runId, ex);
		}
	}

	private void requireNothingRunning(LocalDateTime now) {
		if (this.executor.busy()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, ALREADY_RUNNING);
		}
		closeAbandonedRuns(now);
		if (this.runRepository.existsByStatusAndStartedAtAfter(SyncStatus.RUNNING,
				now.minus(this.properties.abandonedAfter()))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, ALREADY_RUNNING);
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
						"Source " + requested + " is disabled; " + jobSource.disabledHint());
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
