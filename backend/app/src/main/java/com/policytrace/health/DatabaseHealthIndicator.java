package com.policytrace.health;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Runs one real query, so the health check proves the database works and keeps Supabase active. */
@Component("database")
class DatabaseHealthIndicator implements HealthIndicator {

	private final JdbcTemplate jdbc;

	DatabaseHealthIndicator(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Health health() {
		try {
			jdbc.queryForObject("select 1", Integer.class);
			return Health.up().build();
		}
		catch (DataAccessException e) {
			return Health.down().build();
		}
	}

}
