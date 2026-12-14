package br.com.searchjob.sync.model;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.enums.SyncStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyncRunTests {

	private static final LocalDateTime START = LocalDateTime.of(2026, 12, 13, 8, 0);

	private static final LocalDateTime END = START.plusSeconds(30);

	@Test
	void isBornRunningWithZeroedCounters() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);

		assertThat(run.getSource()).isEqualTo(Source.MEU_PADRINHO);
		assertThat(run.getStatus()).isEqualTo(SyncStatus.RUNNING);
		assertThat(run.getStartedAt()).isEqualTo(START);
		assertThat(run.getFinishedAt()).isNull();
		assertThat(run.getReadCount()).isZero();
		assertThat(run.getNewCount()).isZero();
		assertThat(run.getUpdatedCount()).isZero();
		assertThat(run.getDeactivatedCount()).isZero();
		assertThat(run.isOverflow()).isFalse();
		assertThat(run.getMessage()).isNull();
	}

	@Test
	void succeedRecordsCountersAndFinishTime() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);

		run.succeed(END, 10, 4, 3, 1, true, "All jobs on the page were new");

		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.getFinishedAt()).isEqualTo(END);
		assertThat(run.getReadCount()).isEqualTo(10);
		assertThat(run.getNewCount()).isEqualTo(4);
		assertThat(run.getUpdatedCount()).isEqualTo(3);
		assertThat(run.getDeactivatedCount()).isEqualTo(1);
		assertThat(run.isOverflow()).isTrue();
		assertThat(run.getMessage()).isEqualTo("All jobs on the page were new");
		assertThat(run.getStartedAt()).isEqualTo(START);
	}

	@Test
	void failRecordsMessageAndFinishTimeAndKeepsCounters() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);

		run.fail(END, "Source unavailable");

		assertThat(run.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(run.getFinishedAt()).isEqualTo(END);
		assertThat(run.getMessage()).isEqualTo("Source unavailable");
		assertThat(run.getReadCount()).isZero();
		assertThat(run.getNewCount()).isZero();
		assertThat(run.isOverflow()).isFalse();
	}

	@Test
	void succeededRunCannotFinishAgain() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);
		run.succeed(END, 10, 1, 0, 0, false, null);

		assertThatThrownBy(() -> run.succeed(END.plusSeconds(1), 5, 5, 5, 5, false, null))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> run.fail(END.plusSeconds(1), "late failure"))
			.isInstanceOf(IllegalStateException.class);
		assertThat(run.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(run.getFinishedAt()).isEqualTo(END);
		assertThat(run.getReadCount()).isEqualTo(10);
	}

	@Test
	void failedRunCannotFinishAgain() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);
		run.fail(END, "boom");

		assertThatThrownBy(() -> run.succeed(END.plusSeconds(1), 1, 1, 1, 1, false, null))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> run.fail(END.plusSeconds(1), "again")).isInstanceOf(IllegalStateException.class);
		assertThat(run.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(run.getMessage()).isEqualTo("boom");
	}

	@Test
	void negativeCounterIsRejectedAndLeavesTheRunRunning() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);

		assertThatThrownBy(() -> run.succeed(END, -1, 0, 0, 0, false, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> run.succeed(END, 0, -1, 0, 0, false, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> run.succeed(END, 0, 0, -1, 0, false, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> run.succeed(END, 0, 0, 0, -1, false, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(run.getStatus()).isEqualTo(SyncStatus.RUNNING);
		assertThat(run.getFinishedAt()).isNull();
	}

	@Test
	void failWithCountersRecordsWhatWasDoneBeforeTheFailure() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);

		run.fail(END, 20, 7, 12, 1, true, "Source failed: boom");

		assertThat(run.getStatus()).isEqualTo(SyncStatus.FAILED);
		assertThat(run.getFinishedAt()).isEqualTo(END);
		assertThat(run.getReadCount()).isEqualTo(20);
		assertThat(run.getNewCount()).isEqualTo(7);
		assertThat(run.getUpdatedCount()).isEqualTo(12);
		assertThat(run.getDeactivatedCount()).isEqualTo(1);
		assertThat(run.isOverflow()).isTrue();
		assertThat(run.getMessage()).isEqualTo("Source failed: boom");
	}

	@Test
	void failWithCountersRejectsNegativeCountersAndAFinishedRun() {
		SyncRun running = new SyncRun(Source.MEU_PADRINHO, START);
		assertThatThrownBy(() -> running.fail(END, -1, 0, 0, 0, false, "x"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(running.getStatus()).isEqualTo(SyncStatus.RUNNING);

		SyncRun finished = new SyncRun(Source.MEU_PADRINHO, START);
		finished.succeed(END, 1, 1, 0, 0, false, null);
		assertThatThrownBy(() -> finished.fail(END, 0, 0, 0, 0, false, "late"))
			.isInstanceOf(IllegalStateException.class);
		assertThat(finished.getStatus()).isEqualTo(SyncStatus.SUCCEEDED);
		assertThat(finished.getReadCount()).isEqualTo(1);
	}

	@Test
	void markStartedMovesTheStartToTheMomentTheWorkBegins() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);

		run.markStarted(START.plusMinutes(40));

		assertThat(run.getStartedAt()).isEqualTo(START.plusMinutes(40));
		assertThat(run.getStatus()).isEqualTo(SyncStatus.RUNNING);
	}

	@Test
	void markStartedOnAFinishedRunIsRefused() {
		SyncRun run = new SyncRun(Source.MEU_PADRINHO, START);
		run.fail(END, "failed");

		assertThatThrownBy(() -> run.markStarted(END.plusMinutes(1))).isInstanceOf(IllegalStateException.class);
		assertThat(run.getStartedAt()).isEqualTo(START);
	}

}
