package br.com.searchjob.sync.service;

import br.com.searchjob.job.model.Job;
import br.com.searchjob.sync.JobSource;
import br.com.searchjob.sync.JobSourceDisabledException;
import br.com.searchjob.sync.JobSourceRateLimitedException;
import br.com.searchjob.sync.SyncProperties;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;
import br.com.searchjob.sync.repository.SyncRunRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Does the open-job check of one source, recorded in its own {@link SyncRun} (message
 * starting with "Open-job check"). It asks the source, one job at a time, about the jobs
 * {@link OpenJobPicker} chose (up to {@code sync.max-verifications-per-run}): a closed
 * job becomes inactive, an open one has its sync date refreshed, one that cannot be read
 * is counted as failed and the check goes on. A rate limit that did not go away stops it.
 * No transaction is open during the calls to the source (the Hikari pool has one
 * connection).
 * <p>
 * Counters of the run: {@code readCount} = jobs asked about, {@code updatedCount} = jobs
 * confirmed open, {@code deactivatedCount} = jobs found closed, {@code newCount} = 0.
 */
@Component
@RequiredArgsConstructor
public class OpenJobVerifier {

	/** Start of the message of every run made by this class. */
	public static final String MESSAGE_PREFIX = "Open-job check";

	private static final Logger log = LoggerFactory.getLogger(OpenJobVerifier.class);

	private final SyncRunRepository runRepository;

	private final OpenJobPicker picker;

	private final SyncJobWriter writer;

	private final SyncProperties properties;

	private final Clock clock;

	public void run(Long runId, JobSource source) {
		Counters counters = new Counters();
		String failure = null;
		try {
			verify(source, counters);
		}
		catch (JobSourceDisabledException ex) {
			failure = "Source is disabled: " + ex.getMessage();
		}
		catch (RuntimeException ex) {
			log.error("Open-job check {} failed unexpectedly", runId, ex);
			failure = "Unexpected error during the check (see the application log)";
		}
		finish(runId, counters, failure);
	}

	private void verify(JobSource source, Counters counters) {
		List<Job> jobs = this.picker.pick(source.source(), this.properties.maxVerificationsPerRun());
		counters.picked = jobs.size();
		for (Job job : jobs) {
			try {
				Optional<Boolean> open = source.isOpen(job);
				counters.asked++;
				if (open.isEmpty()) {
					counters.unknown++;
				}
				else if (open.get()) {
					this.writer.confirmOpen(job.getId(), LocalDateTime.now(this.clock));
					counters.open++;
				}
				else {
					this.writer.closeJob(job.getId());
					counters.closed++;
				}
			}
			catch (JobSourceDisabledException ex) {
				throw ex;
			}
			catch (JobSourceRateLimitedException ex) {
				counters.failed++;
				counters.rateLimited = true;
				log.warn("Open-job check stopped: {}", ex.getMessage());
				return;
			}
			catch (RuntimeException ex) {
				counters.failed++;
				log.warn("Could not check job {}: {}", job.getId(), ex.toString());
			}
		}
	}

	private void finish(Long runId, Counters counters, String failure) {
		SyncRun run = this.runRepository.findById(runId).orElse(null);
		if (run == null || run.getStatus() != SyncStatus.RUNNING) {
			log.warn("Open-job check {} was not RUNNING when it finished; result not recorded", runId);
			return;
		}
		LocalDateTime now = LocalDateTime.now(this.clock);
		int read = counters.asked + counters.failed;
		String message = message(counters, failure);
		if (failure != null) {
			run.fail(now, read, 0, counters.open, counters.closed, false, message);
		}
		else {
			run.succeed(now, read, 0, counters.open, counters.closed, false, message);
		}
		this.runRepository.save(run);
	}

	private String message(Counters counters, String failure) {
		List<String> parts = new ArrayList<>();
		parts.add(MESSAGE_PREFIX + ((failure != null) ? " failed: " + failure : ""));
		if (counters.picked == 0) {
			parts.add("No open job of interest to check");
		}
		else {
			parts.add("Checked: " + counters.asked);
			parts.add("Still open: " + counters.open);
			parts.add("Closed: " + counters.closed);
		}
		if (counters.unknown > 0) {
			parts.add("Source could not say: " + counters.unknown);
		}
		if (counters.failed > 0) {
			parts.add("Failed: " + counters.failed);
		}
		if (counters.rateLimited) {
			parts.add("Stopped: the source is rate limiting");
		}
		if (counters.picked >= this.properties.maxVerificationsPerRun()) {
			parts.add("Limit reached (" + this.properties.maxVerificationsPerRun()
					+ "), other jobs may wait for the next check");
		}
		return String.join(". ", parts) + ".";
	}

	private static final class Counters {

		int picked;

		int asked;

		int open;

		int closed;

		int unknown;

		int failed;

		boolean rateLimited;

	}

}
