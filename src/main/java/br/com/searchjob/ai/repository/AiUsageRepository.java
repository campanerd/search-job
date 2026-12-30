package br.com.searchjob.ai.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;

/** How many times each user asked the model in each day. */
@Repository
@RequiredArgsConstructor
public class AiUsageRepository {

	private final JdbcClient jdbc;

	/**
	 * Takes one request of the day; false when the user already made {@code limit}. One
	 * statement, so two requests at the same time cannot both take the last one.
	 */
	public boolean tryAcquire(Long userId, LocalDate day, int limit) {
		return this.jdbc.sql("""
				INSERT INTO ai_usage (user_id, usage_day, requests) VALUES (:userId, :day, 1)
				ON CONFLICT (user_id, usage_day) DO UPDATE SET requests = ai_usage.requests + 1
				WHERE ai_usage.requests < :limit
				""").param("userId", userId).param("day", day).param("limit", limit).update() == 1;
	}

}
