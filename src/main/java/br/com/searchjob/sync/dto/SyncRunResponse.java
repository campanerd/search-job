package br.com.searchjob.sync.dto;

import br.com.searchjob.job.enums.Source;
import br.com.searchjob.sync.enums.SyncStatus;
import br.com.searchjob.sync.model.SyncRun;

import java.time.LocalDateTime;

// @formatter:off
public record SyncRunResponse(

		Long id,
		Source source,
		SyncStatus status,
		LocalDateTime startedAt,
		LocalDateTime finishedAt,
		int readCount,
		int newCount,
		int updatedCount,
		int deactivatedCount,
		boolean overflow,
		String message

) {

	public static SyncRunResponse from(SyncRun run) {
		return new SyncRunResponse(run.getId(), run.getSource(), run.getStatus(), run.getStartedAt(),
				run.getFinishedAt(), run.getReadCount(), run.getNewCount(), run.getUpdatedCount(),
				run.getDeactivatedCount(), run.isOverflow(), run.getMessage());
	}

}
// @formatter:on
