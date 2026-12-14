package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * A job source for tests: no network. It answers with whatever {@link #handler} returns
 * and records every call, so a test can see which filters the sync sent.
 */
public class FakeJobSource implements JobSource {

	private final Source source;

	private volatile boolean enabled = true;

	private volatile int pageSize = 10;

	private volatile Function<JobFilter, JobSearchResult> handler = (filter) -> JobSearchResult.empty();

	private volatile Function<JobFilter, JobFilter> normalizer = Function.identity();

	private volatile boolean supportsDetails;

	private volatile boolean supportsOpenCheck;

	private volatile Function<Job, Optional<JobDetails>> detailsHandler = (job) -> Optional.empty();

	private volatile Function<Job, Optional<Boolean>> openHandler = (job) -> Optional.empty();

	private final List<String> detailCalls = new CopyOnWriteArrayList<>();

	private final List<String> openCalls = new CopyOnWriteArrayList<>();

	private final List<Boolean> transactionOpenDuringDetailCalls = new CopyOnWriteArrayList<>();

	private final List<JobFilter> calls = new CopyOnWriteArrayList<>();

	private final List<Boolean> transactionOpenDuringCalls = new CopyOnWriteArrayList<>();

	/** A source that stands for Meu Padrinho. */
	public FakeJobSource() {
		this(Source.MEU_PADRINHO);
	}

	/** A source that stands for the given one (for tests with more than one source). */
	public FakeJobSource(Source source) {
		this.source = source;
	}

	@Override
	public Source source() {
		return this.source;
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
	public JobFilter normalize(JobFilter filter) {
		return this.normalizer.apply(filter);
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		this.calls.add(filter);
		this.transactionOpenDuringCalls.add(TransactionSynchronizationManager.isActualTransactionActive());
		return this.handler.apply(filter);
	}

	@Override
	public boolean supportsDetails() {
		return this.supportsDetails;
	}

	@Override
	public Optional<JobDetails> fetchDetails(Job job) {
		this.detailCalls.add(job.getExternalId());
		this.transactionOpenDuringDetailCalls.add(TransactionSynchronizationManager.isActualTransactionActive());
		return this.detailsHandler.apply(job);
	}

	@Override
	public boolean supportsOpenCheck() {
		return this.supportsOpenCheck;
	}

	@Override
	public Optional<Boolean> isOpen(Job job) {
		this.openCalls.add(job.getExternalId());
		return this.openHandler.apply(job);
	}

	/** Turns the details on and says what each job gets (a handler may throw). */
	public void respondToDetailsWith(Function<Job, Optional<JobDetails>> handler) {
		this.supportsDetails = true;
		this.detailsHandler = handler;
	}

	/** Turns the open-job check on and says what each job gets (a handler may throw). */
	public void respondToOpenCheckWith(Function<Job, Optional<Boolean>> handler) {
		this.supportsOpenCheck = true;
		this.openHandler = handler;
	}

	/** External ids asked for details, in order. */
	public List<String> detailCalls() {
		return List.copyOf(this.detailCalls);
	}

	/** External ids asked about being open, in order. */
	public List<String> openCalls() {
		return List.copyOf(this.openCalls);
	}

	public List<Boolean> transactionOpenDuringDetailCalls() {
		return List.copyOf(this.transactionOpenDuringDetailCalls);
	}

	/** Back to the defaults; call it before each test (the bean is shared). */
	public void reset() {
		this.enabled = true;
		this.pageSize = 10;
		this.normalizer = Function.identity();
		this.handler = (filter) -> JobSearchResult.empty();
		this.calls.clear();
		this.transactionOpenDuringCalls.clear();
		this.supportsDetails = false;
		this.supportsOpenCheck = false;
		this.detailsHandler = (job) -> Optional.empty();
		this.openHandler = (job) -> Optional.empty();
		this.detailCalls.clear();
		this.openCalls.clear();
		this.transactionOpenDuringDetailCalls.clear();
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public void setPageSize(int pageSize) {
		this.pageSize = pageSize;
	}

	/**
	 * Says how this source reduces a filter to what it understands (default: as it is).
	 */
	public void normalizeWith(Function<JobFilter, JobFilter> normalizer) {
		this.normalizer = normalizer;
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
