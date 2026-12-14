package br.com.searchjob.sync;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the sync ({@code sync.*}). Every value has a default, so nothing is needed
 * in {@code application.yml}. The settings of each source have their own prefix (for
 * example {@code sync.meu-padrinho.*}).
 *
 * @param maxSearchesPerRun most searches one run makes on one source; the rest is skipped
 * (and said in the message of the run)
 * @param abandonedAfter a run that is still RUNNING after this time is considered
 * abandoned (the app stopped, for example): it stops blocking new runs and is marked
 * FAILED the next time a run starts
 */
@ConfigurationProperties("sync")
public record SyncProperties(@DefaultValue("20") int maxSearchesPerRun, @DefaultValue("30m") Duration abandonedAfter) {

	public SyncProperties {
		if (maxSearchesPerRun < 1) {
			throw new IllegalArgumentException("sync.max-searches-per-run must be at least 1");
		}
	}

}
