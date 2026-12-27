package com.policytrace;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.springframework.jdbc.core.simple.JdbcClient;

/** For tests of two people at the same moment. The database itself says who is waiting, so no test has to sleep. */
public final class DatabaseLocks {

	private DatabaseLocks() {
	}

	public static void waitUntilBlocked(JdbcClient jdbc, int expected) {
		Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
		int blocked;
		do {
			assertThat(Instant.now()).as("%d requests should be waiting for a lock", expected).isBefore(deadline);
			blocked = jdbc.sql("select count(distinct pid) from pg_locks where not granted")
				.query(Integer.class)
				.single();
		}
		while (blocked < expected);
	}

}
