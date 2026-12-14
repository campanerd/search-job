package br.com.searchjob.sync.dto;

import br.com.searchjob.job.enums.Source;

/**
 * Optional body of {@code POST /sync/verify}: without {@code source} every enabled source
 * that can check open jobs is used.
 */
// @formatter:off
public record VerifyRequest(

		Source source

) {

}
// @formatter:on
