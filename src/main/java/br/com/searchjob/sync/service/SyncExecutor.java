package br.com.searchjob.sync.service;

/**
 * Where the sync runs in the background. The production implementation has one thread, so
 * two runs never overlap; tests replace it to control when the work happens.
 */
public interface SyncExecutor {

	void execute(Runnable task);

}
