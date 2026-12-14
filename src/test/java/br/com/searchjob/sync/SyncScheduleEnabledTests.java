package br.com.searchjob.sync;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;

import java.time.ZoneId;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The schedule turned on by configuration: the cron and the zone are read and one cron
 * task exists. The cron is Feb 29 at 03:00, so it can never fire during the test run.
 */
@SpringBootTest(properties = { "spring.datasource.url=jdbc:sqlite::memory:", "sync.schedule.enabled=true",
		"sync.schedule.cron=0 0 3 29 2 *", "sync.schedule.zone=America/Sao_Paulo" })
@Import(SyncTestConfiguration.class)
class SyncScheduleEnabledTests {

	@Autowired
	private SyncProperties properties;

	@Autowired
	private ScheduledAnnotationBeanPostProcessor scheduler;

	@Test
	void readsTheCronAndTheZoneFromTheConfiguration() {
		assertThat(this.properties.schedule().enabled()).isTrue();
		assertThat(this.properties.schedule().cron()).isEqualTo("0 0 3 29 2 *");
		assertThat(this.properties.schedule().zoneId()).isEqualTo(ZoneId.of("America/Sao_Paulo"));
	}

	@Test
	void registersOneCronTaskWithThatExpression() {
		Set<ScheduledTask> tasks = this.scheduler.getScheduledTasks();

		assertThat(tasks).hasSize(1);
		assertThat(tasks.iterator().next().getTask()).isInstanceOf(CronTask.class);
		assertThat(((CronTask) tasks.iterator().next().getTask()).getExpression()).isEqualTo("0 0 3 29 2 *");
	}

}
