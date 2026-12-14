package br.com.searchjob.sync.service;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.JobFilter;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.dto.SyncRequest;
import br.com.searchjob.sync.dto.SyncRunResponse;
import br.com.searchjob.sync.dto.SyncStartResponse;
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

/**
 * Starts the manual sync. It only checks the request, creates one RUNNING {@link SyncRun}
 * per source and hands the work to the {@link SyncExecutor}; it answers before any
 * request to a source is made. The work itself is in {@link SyncWorker}.
 * <p>
 * Only one sync may be RUNNING at a time. A run that has been RUNNING for longer than
 * {@code sync.abandoned-after} (30 minutes by default) is considered abandoned (the app
 * stopped, for example): it does not block, and it is closed as FAILED here.
 */
@Service
public class SyncService {

	private static final Logger log = LoggerFactory.getLogger(SyncService.class);

	private final Map<Source, JobSource> sources = new EnumMap<>(Source.class);

	private final SyncRunRepository runRepository;

	private final SyncFilterBuilder filterBuilder;

	private final SyncWorker worker;

	private final SyncExecutor executor;

	private final SyncProperties properties;

	private final Clock clock;

	public SyncService(List<JobSource> jobSources, SyncRunRepository runRepository, SyncFilterBuilder filterBuilder,
			SyncWorker worker, SyncExecutor executor, SyncProperties properties, Clock clock) {
		jobSources.forEach((jobSource) -> this.sources.put(jobSource.source(), jobSource));
		this.runRepository = runRepository;
		this.filterBuilder = filterBuilder;
		this.worker = worker;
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
		closeAbandonedRuns(now);
		if (this.runRepository.existsByStatusAndStartedAtAfter(SyncStatus.RUNNING,
				now.minus(this.properties.abandonedAfter()))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "A sync is already running; wait for it to finish");
		}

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

	private void pickSources(Source requested, List<JobSource> toRun, List<Source> disabled) {
		if (requested != null) {
			JobSource jobSource = this.sources.get(requested);
			if (jobSource == null) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Source " + requested + " is not available");
			}
			if (!jobSource.enabled()) {
				throw new ResponseStatusException(HttpStatus.CONFLICT,
						"Source " + requested + " is disabled; turn it on in the configuration to sync it");
			}
			toRun.add(jobSource);
			return;
		}
		for (JobSource jobSource : this.sources.values()) {
			if (jobSource.enabled()) {
				toRun.add(jobSource);
			}
			else {
				disabled.add(jobSource.source());
			}
		}
		if (toRun.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"No job source is enabled; turn one on in the configuration (disabled: " + disabled + ")");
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
