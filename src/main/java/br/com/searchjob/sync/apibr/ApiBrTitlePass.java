package br.com.searchjob.sync.apibr;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.job.model.Job;
import br.com.searchjob.job.repository.JobRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Pass over the API BR jobs already saved: fills the level and the work mode that are
 * still empty with what the title says (see {@link ApiBrTitleReader}). New jobs do not
 * need it, the mapper reads the title before they are saved.
 * <p>
 * There is no mark of "already read": a title that says nothing is read again in every
 * pass. That is only a few regular expressions over a short text, and it lets a better
 * rule reach the old jobs.
 */
@Component
@RequiredArgsConstructor
public class ApiBrTitlePass {

	static final int BLOCK_SIZE = 200;

	private final JobRepository jobRepository;

	private final TransactionTemplate transactions;

	/**
	 * Reads every active API BR job with an empty level or work mode, newest first, one
	 * short transaction per block.
	 * @return how many jobs got at least one of the two
	 */
	public int fillPending() {
		int filled = 0;
		Long before = Long.MAX_VALUE;
		while (before != null) {
			Long start = before;
			Block block = this.transactions.execute((status) -> fillBlock(start));
			filled += block.filled();
			before = block.next();
		}
		return filled;
	}

	private Block fillBlock(Long before) {
		List<Job> jobs = this.jobRepository.findWithoutLevelOrWorkMode(Source.API_BR, before,
				PageRequest.of(0, BLOCK_SIZE));
		int filled = 0;
		for (Job job : jobs) {
			// The jobs are managed: the change is written when the transaction ends
			if (job.fillMissing(ApiBrTitleReader.levelOf(job.getTitle()),
					ApiBrTitleReader.workModeOf(job.getTitle()))) {
				filled++;
			}
		}
		return new Block(filled, (jobs.size() < BLOCK_SIZE) ? null : jobs.getLast().getId());
	}

	/** Jobs filled in a block and where the next one starts (null if it was the last). */
	private record Block(int filled, Long next) {
	}

}
