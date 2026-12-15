package br.com.searchjob.sync;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.scheduling.support.CronExpression;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;

/**
 * Settings of the sync ({@code sync.*}). Every value has a default, so nothing is needed
 * in {@code application.yml}. The settings of each source have their own prefix (for
 * example {@code sync.meu-padrinho.*}).
 *
 * @param maxSearchesPerRun most searches one run makes on one source; the rest is skipped
 * (and said in the message of the run)
 * @param abandonedAfter a run that is still RUNNING after this time, while nothing is
 * running in this app, is considered abandoned (left by another copy of the app, for
 * example): it stops blocking new runs and is marked FAILED the next time a run starts.
 * It does not apply to runs waiting in the queue of this app, and the runs a previous
 * execution of the app left RUNNING are closed when the app starts
 * @param maxDetailsPerRun most job details a run fetches from one source (only sources
 * that have details, see {@link JobSource#supportsDetails()}); the rest waits for the
 * next run
 * @param maxVerificationsPerRun most jobs one open-job check asks a source about
 * @param verify settings of the open-job check ({@code sync.verify.*})
 * @param schedule settings of the daily schedule ({@code sync.schedule.*})
 * @param aiEnrichment settings of the reading of job technologies by the AI
 * ({@code sync.ai-enrichment.*})
 */
@ConfigurationProperties("sync")
public record SyncProperties(@DefaultValue("20") int maxSearchesPerRun, @DefaultValue("30m") Duration abandonedAfter,
		@DefaultValue("30") int maxDetailsPerRun, @DefaultValue("50") int maxVerificationsPerRun,
		@DefaultValue Verify verify, @DefaultValue Schedule schedule, @DefaultValue AiEnrichment aiEnrichment) {

	public SyncProperties {
		if (maxSearchesPerRun < 1) {
			throw new IllegalArgumentException("sync.max-searches-per-run must be at least 1");
		}
		if (maxDetailsPerRun < 1) {
			throw new IllegalArgumentException("sync.max-details-per-run must be at least 1");
		}
		if (maxVerificationsPerRun < 1) {
			throw new IllegalArgumentException("sync.max-verifications-per-run must be at least 1");
		}
	}

	/**
	 * The open-job check looks at jobs somebody applied to or saved, and at the jobs
	 * published in the last {@code recentDays} days that are still active and match some
	 * profile.
	 */
	public record Verify(@DefaultValue("14") int recentDays) {

		public Verify {
			if (recentDays < 1) {
				throw new IllegalArgumentException("sync.verify.recent-days must be at least 1");
			}
		}

	}

	/**
	 * The last step of a sync: the AI reads the text of the jobs that still have no
	 * technology (see {@code JobTechnologyEnricher}). Off by default; it also needs the
	 * AI itself to be on and have a key ({@code ai.*}). At most {@code maxPerRun} jobs
	 * per execution of the sync, only jobs published in the last {@code maxAgeDays} days.
	 */
	public record AiEnrichment(@DefaultValue("false") boolean enabled, @DefaultValue("30") int maxPerRun,
			@DefaultValue("7") int maxAgeDays) {

		public AiEnrichment {
			if (maxPerRun < 1) {
				throw new IllegalArgumentException("sync.ai-enrichment.max-per-run must be at least 1");
			}
			if (maxAgeDays < 1) {
				throw new IllegalArgumentException("sync.ai-enrichment.max-age-days must be at least 1");
			}
		}

	}

	/**
	 * The daily schedule: off by default. {@code cron} has six fields (second, minute,
	 * hour, day, month, weekday) and {@code zone} is a time zone name such as
	 * {@code America/Sao_Paulo} (empty: the zone of the machine).
	 */
	public record Schedule(@DefaultValue("false") boolean enabled, @DefaultValue("0 0 7 * * *") String cron,
			@DefaultValue("") String zone) {

		public Schedule {
			if (enabled && !CronExpression.isValidExpression(cron)) {
				throw new IllegalArgumentException("sync.schedule.cron is not a valid cron expression: " + cron);
			}
			if (enabled) {
				zoneId(zone);
			}
		}

		public ZoneId zoneId() {
			return zoneId(this.zone);
		}

		private static ZoneId zoneId(String zone) {
			if (zone == null || zone.isBlank()) {
				return ZoneId.systemDefault();
			}
			try {
				return ZoneId.of(zone.trim());
			}
			catch (DateTimeException ex) {
				throw new IllegalArgumentException("sync.schedule.zone is not a valid time zone: " + zone, ex);
			}
		}

	}

}
