package br.com.searchjob.sync.service;

/**
 * Where the sync runs in the background. The production implementation has one thread, so
 * two runs never overlap; tests replace it to control when the work happens.
 */
public interface SyncExecutor {

	void execute(Runnable task);

	/**
	 * Whether some task is queued or still running. It is the lock of "one sync at a
	 * time": it lives in memory, so it is always true for work that is really in this
	 * application and never true for what a previous execution of the app left behind.
	 */
	boolean busy();

}
