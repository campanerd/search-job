package br.com.searchjob.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.testcontainers.postgresql.PostgreSQLContainer;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Gives every Spring test context its own database in a real Postgres (Testcontainers),
 * so the tests do not depend on an in-memory fake. It is registered in
 * {@code META-INF/spring.factories}, so no test class needs to mention it.
 * <p>
 * One container is started for the whole test run (it is removed when the JVM ends). Each
 * Spring context gets a new empty database in it, which keeps the isolation the tests had
 * with one in-memory database per context: Flyway runs again and no rows are shared. The
 * properties are added in front of the others, so they win over anything set in
 * {@code @SpringBootTest(properties = ...)}.
 * <p>
 * Needs Docker. If Docker is not running, the first test fails with the Testcontainers
 * message.
 */
public class PostgresTestInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

	private static PostgreSQLContainer postgres;

	@Override
	public void initialize(ConfigurableApplicationContext context) {
		PostgreSQLContainer container = container();
		String database = "t" + UUID.randomUUID().toString().replace("-", "");
		createDatabase(container, database);
		String url = "jdbc:postgresql://" + container.getHost() + ":" + container.getMappedPort(5432) + "/" + database;
		TestPropertyValues
			.of("spring.datasource.url=" + url, "spring.datasource.username=" + container.getUsername(),
					"spring.datasource.password=" + container.getPassword(),
					// Many contexts stay cached at once: no idle connections kept open
					"spring.datasource.hikari.maximum-pool-size=5", "spring.datasource.hikari.minimum-idle=0")
			.applyTo(context.getEnvironment());
	}

	private static synchronized PostgreSQLContainer container() {
		if (postgres == null) {
			PostgreSQLContainer container = new PostgreSQLContainer("postgres:17-alpine");
			// Tests do not need to survive a crash: faster writes. The limit of
			// connections is
			// raised because each cached context keeps its own pool.
			container.withCommand("postgres", "-c", "max_connections=500", "-c", "fsync=off", "-c",
					"synchronous_commit=off", "-c", "full_page_writes=off");
			container.start();
			postgres = container;
		}
		return postgres;
	}

	private static void createDatabase(PostgreSQLContainer container, String database) {
		try (Connection connection = DriverManager.getConnection(container.getJdbcUrl(), container.getUsername(),
				container.getPassword()); Statement statement = connection.createStatement()) {
			statement.execute("CREATE DATABASE " + database);
		}
		catch (SQLException ex) {
			throw new IllegalStateException("Could not create the test database " + database, ex);
		}
	}

}
