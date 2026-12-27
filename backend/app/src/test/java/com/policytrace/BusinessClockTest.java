package com.policytrace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.CompletableFuture;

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

	/** Demo data is saved with the day of the story, but by one thread only, and the real time stays real. */
	@Test
	void anotherDayIsOnlyForTheWorkItself() {
		Instant now = Instant.parse("2026-12-26T18:00:00Z");
		BusinessClock clock = new BusinessClock(Clock.fixed(now, ZoneOffset.UTC));

		String inside = clock.on(LocalDate.of(2026, 7, 6), () -> clock.today() + " " + clock.shownTime() + " " + clock.now()
				+ " " + CompletableFuture.supplyAsync(clock::today).join());

		assertThat(inside).isEqualTo("2026-07-06 2026-07-06T19:00:00Z 2026-12-26T18:00:00Z 2026-12-26");
		assertThatThrownBy(() -> clock.on(LocalDate.of(2026, 7, 6), () -> {
			throw new IllegalStateException("x");
		})).hasMessage("x");
		assertThat(clock.today()).isEqualTo("2026-12-26");
		assertThat(clock.shownTime()).isEqualTo(now);
	}

}
