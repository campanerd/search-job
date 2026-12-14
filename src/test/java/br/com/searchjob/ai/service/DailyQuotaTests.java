package br.com.searchjob.ai.service;

import br.com.searchjob.ai.client.AiClient;
import br.com.searchjob.ai.client.AiException;
import br.com.searchjob.ai.client.AiProperties;
import br.com.searchjob.ai.client.AiRequest;
import br.com.searchjob.ai.client.AiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The daily limit of requests and the checks of the gateway. No provider is involved. */
class DailyQuotaTests {

	/** A clock the test can move. */
	private static final class MovableClock extends Clock {

		private Instant now = Instant.parse("2026-12-13T10:00:00Z");

		void advance(Duration duration) {
			this.now = this.now.plus(duration);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return this.now;
		}

	}

	private static AiProperties properties(boolean enabled, String key, int perDay) {
		return new AiProperties(enabled, "http://localhost/v1", "m", key, perDay, Duration.ofSeconds(5), 12000, 1000,
				20, Duration.ofSeconds(10));
	}

	@Test
	void refusesAboveTheLimitAndStartsAgainOnTheNextDay() {
		MovableClock clock = new MovableClock();
		DailyQuota quota = new DailyQuota(3, clock);

		assertThat(quota.tryAcquire()).isTrue();
		assertThat(quota.tryAcquire()).isTrue();
		assertThat(quota.tryAcquire()).isTrue();
		assertThat(quota.tryAcquire()).isFalse();
		assertThat(quota.used()).isEqualTo(3);

		// still the same day, later
		clock.advance(Duration.ofHours(13));
		assertThat(quota.tryAcquire()).isFalse();

		// midnight passed
		clock.advance(Duration.ofHours(1));
		assertThat(quota.tryAcquire()).isTrue();
		assertThat(quota.used()).isEqualTo(1);
	}

	@Test
	void theGatewayCountsEachCallAndAnswers429WhenTheLimitIsReached() {
		AtomicInteger calls = new AtomicInteger();
		AiClient client = (request) -> {
			calls.incrementAndGet();
			return new AiResponse("{}", "m");
		};
		AiGateway gateway = new AiGateway(properties(true, "key", 2), client, new MovableClock());
		AiRequest request = new AiRequest("s", "u", true);

		gateway.ask(request);
		gateway.ask(request);
		assertThatThrownBy(() -> gateway.ask(request)).isInstanceOfSatisfying(AiException.class, (ex) -> {
			assertThat(ex.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(ex.getMessage()).contains("limite diário de 2");
		});
		assertThat(calls).hasValue(2);
	}

	@Test
	void theGatewayAnswers503WhenTheAiIsOffOrHasNoKeyAndDoesNotSpendTheQuota() {
		AiClient client = (request) -> {
			throw new AssertionError("must not be called");
		};
		AiRequest request = new AiRequest("s", "u", true);
		for (AiProperties off : new AiProperties[] { properties(false, "key", 5), properties(true, "", 5),
				properties(true, "   ", 5) }) {
			AiGateway gateway = new AiGateway(off, client, new MovableClock());
			assertThatThrownBy(() -> gateway.ask(request)).isInstanceOfSatisfying(AiException.class, (ex) -> {
				assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
				assertThat(ex.getMessage()).contains("AI_API_KEY");
			});
			assertThat(gateway.quota().used()).isZero();
		}
	}

}
