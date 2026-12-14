package br.com.searchjob.sync.dto;

import br.com.searchjob.job.enums.Source;

import java.util.List;

/**
 * Answer of {@code POST /sync}: one run per source that was started (all of them RUNNING
 * at this point) and the sources that were left out because they are disabled.
 */
// @formatter:off
public record SyncStartResponse(

		List<SyncRunResponse> runs,
		List<Source> disabledSources

) {

}
// @formatter:on
