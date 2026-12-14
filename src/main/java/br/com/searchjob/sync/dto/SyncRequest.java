package br.com.searchjob.sync.dto;

import br.com.searchjob.job.enums.Source;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Both fields are optional: without {@code source} every enabled source is synced, and
 * without {@code profileIds} every profile is used.
 */
// @formatter:off
public record SyncRequest(

		Source source,
		@Size(max = 100) List<@NotNull Long> profileIds

) {

}
// @formatter:on
