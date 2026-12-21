package br.com.searchjob.auth.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttemptLimiterTests {

	private final MovableClock clock = new MovableClock();

	private final AttemptLimiter limiter = new AttemptLimiter(3, Duration.ofMinutes(15), this.clock);

	@Test
	void allowsTheLimitAndRefusesTheNextAttemptUntilTheWindowEnds() {
		for (int attempt = 1; attempt <= 3; attempt++) {
			this.limiter.consume("1.2.3.4");
		}

		this.clock.advance(Duration.ofMinutes(10));
		assertThatThrownBy(() -> this.limiter.consume("1.2.3.4")).isInstanceOfSatisfying(TooManyAttemptsException.class,
				(ex) -> assertThat(ex.getRetryAfterSeconds()).isEqualTo(300));

		this.clock.advance(Duration.ofMinutes(5));
		assertThatCode(() -> this.limiter.consume("1.2.3.4")).doesNotThrowAnyException();
	}

	@Test
	void countsEachKeyApart() {
		for (int attempt = 1; attempt <= 3; attempt++) {
			this.limiter.consume("1.2.3.4");
		}

		assertThatCode(() -> this.limiter.consume("5.6.7.8")).doesNotThrowAnyException();
	}

	@Test
	void resetForgetsTheAttempts() {
		for (int attempt = 1; attempt <= 3; attempt++) {
			this.limiter.consume("davi@example.com");
		}
		this.limiter.reset("davi@example.com");

		assertThatCode(() -> this.limiter.consume("davi@example.com")).doesNotThrowAnyException();
	}

	@Test
	void aFloodNeverMovesTheWindowForward() {
		for (int attempt = 1; attempt <= 1000; attempt++) {
			try {
				this.limiter.consume("1.2.3.4");
			}
			catch (TooManyAttemptsException ex) {
				// expected after the third
			}
		}

		this.clock.advance(Duration.ofMinutes(15));
		assertThatCode(() -> this.limiter.consume("1.2.3.4")).doesNotThrowAnyException();
	}

	@Test
	void refusesAnInvalidLimit() {
		assertThatThrownBy(() -> new AttemptLimiter(0, Duration.ofMinutes(1), this.clock))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AttemptLimiter(1, Duration.ZERO, this.clock))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private static final class MovableClock extends Clock {

		private Instant now = Instant.parse("2026-12-21T10:00:00Z");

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

}
