package br.com.searchjob.support;

import org.springframework.core.Ordered;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.support.AbstractTestExecutionListener;

/**
 * Empties the database before each test class that has a Spring context. Classes with the
 * same configuration share one context, and so one database; Postgres checks foreign
 * keys, so a class that cleans only the tables it knows about could be stopped by rows
 * another class left behind, and which class runs first depends on the machine. With this
 * listener no class depends on what the previous one did. It is registered in
 * {@code META-INF/spring.factories}.
 */
public class EmptyDatabaseTestListener extends AbstractTestExecutionListener {

	@Override
	public int getOrder() {
		// After the context is available, before the test instance is prepared
		return Ordered.LOWEST_PRECEDENCE - 100;
	}

	@Override
	public void beforeTestMethod(TestContext testContext) {
		LoggedInMockMvcConfiguration.resetUser();
	}

	@Override
	public void beforeTestClass(TestContext testContext) {
		JdbcTemplate jdbc = testContext.getApplicationContext().getBeanProvider(JdbcTemplate.class).getIfAvailable();
		if (jdbc != null) {
			TestTables.clear(jdbc);
		}
	}

}
