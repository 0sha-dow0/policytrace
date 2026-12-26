package com.policytrace.health;

import java.sql.Connection;
import java.sql.Statement;

import javax.sql.DataSource;

import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

/** Runs one real query, so the health check proves the database works and keeps Supabase active. */
@Component("database")
class DatabaseHealthIndicator extends AbstractHealthIndicator {

	/** Added to the pool's own waiting limits in application.yml, this keeps the answer under 10 seconds. */
	private static final int QUERY_TIMEOUT_MS = 2500;

	private final DataSource dataSource;

	DatabaseHealthIndicator(DataSource dataSource) {
		super("The database health check failed");
		this.dataSource = dataSource;
	}

	/** Any exception becomes DOWN in the parent class. */
	@Override
	protected void doHealthCheck(Health.Builder builder) throws Exception {
		try (Connection connection = dataSource.getConnection()) {
			// A network timeout, because a query timeout does not help when the server stops answering.
			// The pool restores its own value when the connection is returned.
			connection.setNetworkTimeout(Runnable::run, QUERY_TIMEOUT_MS);
			try (Statement statement = connection.createStatement()) {
				statement.execute("select 1");
			}
			builder.up();
		}
	}

}
