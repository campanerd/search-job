package br.com.searchjob.sync.model;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.enums.SyncStatus;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * One run of the sync robot on a job source. It is born {@link SyncStatus#RUNNING} and
 * finishes once, either with {@link #succeed} or with {@link #fail}. The caller provides
 * the clock (no hidden clock here).
 */
@Entity
@Table(name = "sync_run")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SyncRun {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(columnDefinition = "INTEGER")
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20, updatable = false)
	private Source source;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private SyncStatus status;

	/**
	 * When the work began. A run is created when it is asked for and may wait in the
	 * queue behind another one, so the worker moves this to the moment it really starts
	 * (see {@link #markStarted}).
	 */
	@Column(nullable = false)
	private LocalDateTime startedAt;

	private LocalDateTime finishedAt;

	@Column(nullable = false)
	private int readCount;

	@Column(nullable = false)
	private int newCount;

	@Column(nullable = false)
	private int updatedCount;

	@Column(nullable = false)
	private int deactivatedCount;

	/**
	 * True when every job read was new and the source said it had more, so some job may
	 * have been left behind.
	 */
	@Column(nullable = false, columnDefinition = "INTEGER")
	private boolean overflow;

	/**
	 * Overflow warning or failure reason.
	 */
	@Column(columnDefinition = "TEXT")
	private String message;

	public SyncRun(Source source, LocalDateTime now) {
		this.source = source;
		this.status = SyncStatus.RUNNING;
		this.startedAt = now;
	}

	/**
	 * Records the moment the work really began (the run was created when it was asked for
	 * and may have waited in the queue).
	 * @throws IllegalStateException if the run is not {@code RUNNING}
	 */
	public void markStarted(LocalDateTime now) {
		requireRunning();
		this.startedAt = now;
	}

	/**
	 * Finishes the run with success and records the counters.
	 * @throws IllegalStateException if the run is not {@code RUNNING}
	 * @throws IllegalArgumentException if a counter is negative
	 */
	public void succeed(LocalDateTime now, int read, int added, int updated, int deactivated, boolean overflow,
			String message) {
		requireRunning();
		if (read < 0 || added < 0 || updated < 0 || deactivated < 0) {
			throw new IllegalArgumentException("Counters cannot be negative");
		}
		this.status = SyncStatus.SUCCEEDED;
		this.finishedAt = now;
		this.readCount = read;
		this.newCount = added;
		this.updatedCount = updated;
		this.deactivatedCount = deactivated;
		this.overflow = overflow;
		this.message = message;
	}

	/**
	 * Finishes the run with failure. The counters already accumulated stay as they are.
	 * @throws IllegalStateException if the run is not {@code RUNNING}
	 */
	public void fail(LocalDateTime now, String message) {
		requireRunning();
		this.status = SyncStatus.FAILED;
		this.finishedAt = now;
		this.message = message;
	}

	/**
	 * Finishes the run with failure and records what was done before it failed.
	 * @throws IllegalStateException if the run is not {@code RUNNING}
	 * @throws IllegalArgumentException if a counter is negative
	 */
	public void fail(LocalDateTime now, int read, int added, int updated, int deactivated, boolean overflow,
			String message) {
		requireRunning();
		if (read < 0 || added < 0 || updated < 0 || deactivated < 0) {
			throw new IllegalArgumentException("Counters cannot be negative");
		}
		fail(now, message);
		this.readCount = read;
		this.newCount = added;
		this.updatedCount = updated;
		this.deactivatedCount = deactivated;
		this.overflow = overflow;
	}

	private void requireRunning() {
		if (this.status != SyncStatus.RUNNING) {
			throw new IllegalStateException("Sync run already finished with status " + this.status);
		}
	}

}
