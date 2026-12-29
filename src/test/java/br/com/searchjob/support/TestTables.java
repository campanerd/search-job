package br.com.searchjob.support;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Empties every table, children before parents. Test classes that share a Spring context
 * share its database, and Postgres checks foreign keys, so a class that deletes jobs or
 * users must not be stopped by rows another class left pointing at them.
 */
public final class TestTables {

	// Children first: each table only points to the ones further down the list
	private static final List<String> CHILDREN_FIRST = List.of("ai_usage", "password_reset_token", "refresh_token", "application_answer",
			"job_analysis", "job_enrichment", "job_application", "job_technology", "user_skill", "profile_technology",
			"profile", "app_user", "technology", "job", "search", "sync_run");

	private TestTables() {
	}

	public static void clear(JdbcTemplate jdbc) {
		for (String table : CHILDREN_FIRST) {
			jdbc.update("DELETE FROM " + table);
		}
	}

}
