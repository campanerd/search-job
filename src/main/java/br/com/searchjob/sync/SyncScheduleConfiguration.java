package br.com.searchjob.sync;

import br.com.searchjob.sync.service.SyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;

/**
 * The daily sync. It exists only when {@code sync.schedule.enabled=true} (off by
 * default), so nothing is ever scheduled in tests or in a normal run. At the time of
 * {@code sync.schedule.cron} (zone {@code sync.schedule.zone}) it does what
 * {@code POST /sync} does and then the open-job check; see
 * {@link SyncService#startScheduled()}. The task only queues the work, so the scheduler
 * thread is free again at once, and it never throws.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "sync.schedule", name = "enabled", havingValue = "true")
public class SyncScheduleConfiguration implements SchedulingConfigurer {

	private static final Logger log = LoggerFactory.getLogger(SyncScheduleConfiguration.class);

	private final SyncService syncService;

	private final SyncProperties properties;

	SyncScheduleConfiguration(SyncService syncService, SyncProperties properties) {
		this.syncService = syncService;
		this.properties = properties;
	}

	@Override
	public void configureTasks(ScheduledTaskRegistrar registrar) {
		SyncProperties.Schedule schedule = this.properties.schedule();
		log.info("Daily sync scheduled: cron '{}' in zone {}", schedule.cron(), schedule.zoneId());
		registrar.addCronTask(new CronTask(this::runDaily, new CronTrigger(schedule.cron(), schedule.zoneId())));
	}

	/**
	 * Never lets an exception out: a task that throws is only logged by the scheduler.
	 */
	void runDaily() {
		try {
			this.syncService.startScheduled();
		}
		catch (RuntimeException ex) {
			log.error("Daily sync failed", ex);
		}
	}

}
