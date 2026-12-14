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

	@Override
	public synchronized void execute(Runnable task) {
		this.queue.add(task);
	}

	public synchronized int pending() {
		return this.queue.size();
	}

	/** Runs everything that is queued, in order, on the calling thread. */
	public void drain() {
		Runnable task;
		while ((task = poll()) != null) {
			task.run();
		}
	}

	public synchronized void discard() {
		this.queue.clear();
	}

	private synchronized Runnable poll() {
		return this.queue.poll();
	}

}
