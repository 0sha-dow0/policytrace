package com.policytrace;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BusinessClockTest {

	/** Pacific time is 8 hours behind UTC in winter and 7 in summer. */
	@ParameterizedTest
	@CsvSource({ "2026-01-02T07:59:59Z, 2026-01-01", "2026-01-02T08:00:00Z, 2026-01-02",
			"2026-07-02T06:59:59Z, 2026-07-01", "2026-07-02T07:00:00Z, 2026-07-02" })
	void todayIsTheDateInPacificTime(Instant instant, LocalDate today) {
		BusinessClock clock = new BusinessClock(Clock.fixed(instant, ZoneOffset.UTC));

		assertThat(clock.today()).isEqualTo(today);
		assertThat(clock.now()).isEqualTo(instant);
	}

	/** Linux gives nanoseconds, and the database would round them away. */
	@Test
	void timesHaveThePrecisionOfTheDatabase() {
		BusinessClock clock = new BusinessClock(
				Clock.fixed(Instant.parse("2026-01-02T08:00:00.123456789Z"), ZoneOffset.UTC));

		assertThat(clock.now()).isEqualTo(Instant.parse("2026-01-02T08:00:00.123456Z"));
	}

}
