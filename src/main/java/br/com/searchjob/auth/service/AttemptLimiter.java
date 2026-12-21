package br.com.searchjob.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/** Counts attempts per key in a fixed window, in memory (one server). */
public class AttemptLimiter {

	private static final int PURGE_ABOVE = 10_000;

	private final int maxAttempts;

	private final Duration window;

	private final Clock clock;

	private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

	public AttemptLimiter(int maxAttempts, Duration window, Clock clock) {
		if (maxAttempts < 1 || window.isNegative() || window.isZero()) {
			throw new IllegalArgumentException("maxAttempts must be at least 1 and window must be positive");
		}
		this.maxAttempts = maxAttempts;
		this.window = window;
		this.clock = clock;
	}

	public void consume(String key) {
		Instant now = this.clock.instant();
		if (this.windows.size() > PURGE_ABOVE) {
			this.windows.values().removeIf((current) -> !now.isBefore(current.end()));
		}
		Window updated = this.windows.compute(key, (ignored, current) -> {
			if (current == null || !now.isBefore(current.end())) {
				return new Window(now.plus(this.window), 1);
			}
			return new Window(current.end(), Math.min(current.attempts() + 1, this.maxAttempts + 1));
		});
		if (updated.attempts() > this.maxAttempts) {
			throw new TooManyAttemptsException(Duration.between(now, updated.end()));
		}
	}

	public void reset(String key) {
		this.windows.remove(key);
	}

	public void clear() {
		this.windows.clear();
	}

	private record Window(Instant end, int attempts) {
	}

}
