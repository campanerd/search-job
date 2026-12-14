package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * A job source for tests: no network. It answers with whatever {@link #handler} returns
 * and records every call, so a test can see which filters the sync sent.
 */
public class FakeJobSource implements JobSource {

	private volatile boolean enabled = true;

	private volatile int pageSize = 10;

	private volatile Function<JobFilter, JobSearchResult> handler = (filter) -> JobSearchResult.empty();

	private final List<JobFilter> calls = new CopyOnWriteArrayList<>();

	private final List<Boolean> transactionOpenDuringCalls = new CopyOnWriteArrayList<>();

	@Override
	public Source source() {
		return Source.MEU_PADRINHO;
	}

	@Override
	public boolean enabled() {
		return this.enabled;
	}

	@Override
	public int pageSize() {
		return this.pageSize;
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		this.calls.add(filter);
		this.transactionOpenDuringCalls.add(TransactionSynchronizationManager.isActualTransactionActive());
		return this.handler.apply(filter);
	}

	/** Back to the defaults; call it before each test (the bean is shared). */
	public void reset() {
		this.enabled = true;
		this.pageSize = 10;
		this.handler = (filter) -> JobSearchResult.empty();
		this.calls.clear();
		this.transactionOpenDuringCalls.clear();
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public void setPageSize(int pageSize) {
		this.pageSize = pageSize;
	}

	public void respondWith(Function<JobFilter, JobSearchResult> handler) {
		this.handler = handler;
	}

	/** Every search gets this same answer. */
	public void alwaysRespondWith(JobSearchResult result) {
		this.handler = (filter) -> result;
	}

	public List<JobFilter> calls() {
		return List.copyOf(this.calls);
	}

	/** One entry per call: whether a transaction was open while the source was read. */
	public List<Boolean> transactionOpenDuringCalls() {
		return List.copyOf(this.transactionOpenDuringCalls);
	}

	/** A job as a source would return it (not saved), with made-up data. */
	public static Job job(String externalId, String title) {
		return Job.builder()
			.source(Source.MEU_PADRINHO)
			.externalId(externalId)
			.title(title)
			.company("Acme")
			.active(true)
			.syncedAt(LocalDateTime.of(2026, 12, 1, 12, 0))
			.build();
	}

}
