package br.com.searchjob.sync;

import br.com.searchjob.sync.service.SyncExecutor;

import java.util.ArrayDeque;
import java.util.Queue;

/**
 * Executor for tests: it only queues the work. The test decides when it happens with
 * {@link #drain()}, so "POST answers before the work runs" can be checked without any
 * sleep.
 */
public class ManualSyncExecutor implements SyncExecutor {

	private final Queue<Runnable> queue = new ArrayDeque<>();

	private int running;

	private boolean rejecting;

	@Override
	public synchronized void execute(Runnable task) {
		if (this.rejecting) {
			throw new IllegalStateException("The executor refuses new work (test)");
		}
		this.queue.add(task);
	}

	/** From now on {@link #execute} throws, like an executor that was shut down. */
	public synchronized void rejectNewWork() {
		this.rejecting = true;
	}

	/** Busy while something is queued or running, like the real executor. */
	@Override
	public synchronized boolean busy() {
		return !this.queue.isEmpty() || this.running > 0;
	}

	public synchronized int pending() {
		return this.queue.size();
	}

	/** Runs everything that is queued, in order, on the calling thread. */
	public void drain() {
		Runnable task;
		while ((task = start()) != null) {
			try {
				task.run();
			}
			finally {
				finish();
			}
		}
	}

	/** Forgets what is queued and goes back to accepting work. */
	public synchronized void discard() {
		this.queue.clear();
		this.rejecting = false;
	}

	private synchronized Runnable start() {
		Runnable task = this.queue.poll();
		if (task != null) {
			this.running++;
		}
		return task;
	}

	private synchronized void finish() {
		this.running--;
	}

}
