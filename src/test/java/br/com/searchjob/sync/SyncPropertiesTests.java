package br.com.searchjob.sync;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite::memory:")
class SyncPropertiesTests {

	@Autowired
	private SyncProperties properties;

	@Test
	void hasDefaultsWithoutAnythingInApplicationYml() {
		assertThat(this.properties.maxSearchesPerRun()).isEqualTo(20);
		assertThat(this.properties.abandonedAfter()).isEqualTo(Duration.ofMinutes(30));
		assertThat(this.properties.maxDetailsPerRun()).isEqualTo(30);
		assertThat(this.properties.maxVerificationsPerRun()).isEqualTo(50);
		assertThat(this.properties.verify().recentDays()).isEqualTo(14);
		assertThat(this.properties.schedule().enabled()).isFalse();
		assertThat(this.properties.schedule().cron()).isEqualTo("0 0 7 * * *");
		assertThat(this.properties.aiEnrichment().enabled()).isFalse();
		assertThat(this.properties.aiEnrichment().maxPerRun()).isEqualTo(30);
		assertThat(this.properties.aiEnrichment().maxAgeDays()).isEqualTo(7);
	}

	@Test
	void theAiStepNeedsAtLeastOneJobPerRunAndOneDayOfAge() {
		assertThatThrownBy(() -> new SyncProperties.AiEnrichment(true, 0, 7))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("sync.ai-enrichment.max-per-run");
		assertThatThrownBy(() -> new SyncProperties.AiEnrichment(true, 30, 0))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("sync.ai-enrichment.max-age-days");
		assertThat(new SyncProperties.AiEnrichment(true, 1, 1).maxPerRun()).isEqualTo(1);
	}

	@Test
	void rejectsALimitBelowOne() {
		assertThatThrownBy(() -> properties(0, 30, 50)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> properties(20, 0, 50)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("max-details-per-run");
		assertThatThrownBy(() -> properties(20, 30, 0)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("max-verifications-per-run");
		assertThatThrownBy(() -> new SyncProperties.Verify(0)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void anInvalidCronOrZoneIsRejectedOnlyWhenTheScheduleIsOn() {
		assertThatThrownBy(() -> new SyncProperties.Schedule(true, "isto nao e cron", ""))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("sync.schedule.cron");
		assertThatThrownBy(() -> new SyncProperties.Schedule(true, "0 0 7 * * *", "Marte/Olympus"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("sync.schedule.zone");
		assertThat(new SyncProperties.Schedule(false, "isto nao e cron", "").enabled()).isFalse();
	}

	@Test
	void emptyZoneMeansTheZoneOfTheMachine() {
		assertThat(new SyncProperties.Schedule(true, "0 0 7 * * *", "").zoneId()).isEqualTo(ZoneId.systemDefault());
	}

	private static SyncProperties properties(int searches, int details, int verifications) {
		return new SyncProperties(searches, Duration.ofMinutes(30), details, verifications,
				new SyncProperties.Verify(14), new SyncProperties.Schedule(false, "0 0 7 * * *", ""),
				new SyncProperties.AiEnrichment(false, 30, 7));
	}

}
