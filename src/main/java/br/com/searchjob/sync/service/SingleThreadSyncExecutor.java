package br.com.searchjob.sync.service;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs the tasks one at a time, in order, on its own thread (not the web server's). The
 * thread is a daemon, so it never keeps the app from stopping. It counts the tasks that
 * were handed over and have not finished, which is what {@link #busy()} answers.
 */
@Component
public class SingleThreadSyncExecutor implements SyncExecutor, DisposableBean {

	private final ExecutorService executor = Executors.newSingleThreadExecutor((task) -> {
		Thread thread = new Thread(task, "sync-runner");
		thread.setDaemon(true);
		return thread;
	});

	private final AtomicInteger unfinished = new AtomicInteger();

	@Override
	public void execute(Runnable task) {
		this.unfinished.incrementAndGet();
		try {
			this.executor.execute(() -> {
				try {
					task.run();
				}
				finally {
					this.unfinished.decrementAndGet();
				}
			});
		}
		catch (RuntimeException ex) {
			// Never queued (for example, the executor was shut down)
			this.unfinished.decrementAndGet();
			throw ex;
		}
	}

	@Override
	public boolean busy() {
		return this.unfinished.get() > 0;
	}

	@Override
	public void destroy() {
		this.executor.shutdownNow();
	}

}
