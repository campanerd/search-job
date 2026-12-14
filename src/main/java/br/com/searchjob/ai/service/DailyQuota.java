package br.com.searchjob.ai.service;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Counts the requests made to the provider in the current day and refuses the ones above
 * the limit. The count lives in memory: it starts at zero when the day changes (by the
 * clock of the app) and when the app restarts.
 */
public class DailyQuota {

	private final int limit;

	private final Clock clock;

	private LocalDate day;

	private int used;

	public DailyQuota(int limit, Clock clock) {
		this.limit = limit;
		this.clock = clock;
	}

	/** Takes one request of the quota; false when the limit of the day was reached. */
	public synchronized boolean tryAcquire() {
		rollOver();
		if (this.used >= this.limit) {
			return false;
		}
		this.used++;
		return true;
	}

	/** Requests used today. */
	public synchronized int used() {
		rollOver();
		return this.used;
	}

	public int limit() {
		return this.limit;
	}

	private void rollOver() {
		LocalDate today = LocalDate.now(this.clock);
		if (!today.equals(this.day)) {
			this.day = today;
			this.used = 0;
		}
	}

}
