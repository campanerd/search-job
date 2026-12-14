package br.com.searchjob.sync.service;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs the tasks one at a time, in order, on its own thread (not the web server's). The
 * thread is a daemon, so it never keeps the app from stopping.
 */
@Component
public class SingleThreadSyncExecutor implements SyncExecutor, DisposableBean {

	private final ExecutorService executor = Executors.newSingleThreadExecutor((task) -> {
		Thread thread = new Thread(task, "sync-runner");
		thread.setDaemon(true);
		return thread;
	});

	@Override
	public void execute(Runnable task) {
		this.executor.execute(task);
	}

	@Override
	public void destroy() {
		this.executor.shutdownNow();
	}

}
