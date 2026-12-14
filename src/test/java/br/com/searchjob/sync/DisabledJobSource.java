package br.com.searchjob.sync;

import br.com.searchjob.job.enums.Source;

/**
 * A source that is off, for tests: the sync lists it as disabled and never calls it. If
 * something calls it anyway, it fails like a real source that is off.
 */
public class DisabledJobSource implements JobSource {

	private final Source source;

	public DisabledJobSource(Source source) {
		this.source = source;
	}

	@Override
	public Source source() {
		return this.source;
	}

	@Override
	public boolean enabled() {
		return false;
	}

	@Override
	public String disabledHint() {
		return "turn on " + this.source + " (test hint)";
	}

	@Override
	public int pageSize() {
		return 10;
	}

	@Override
	public JobSearchResult fetchLatest(JobFilter filter) {
		throw new JobSourceDisabledException(this.source + " is disabled in tests");
	}

}
