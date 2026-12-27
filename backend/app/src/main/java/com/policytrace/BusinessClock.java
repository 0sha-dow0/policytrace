package com.policytrace;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;

/** The only place that asks for the current time. "Today" is the date in US Pacific time, exact times are UTC. */
@Component
public class BusinessClock {

	private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Los_Angeles");

	private final Clock clock;

	public BusinessClock() {
		this(Clock.systemUTC());
	}

	/** For tests, which fix the time. */
	public BusinessClock(Clock clock) {
		this.clock = clock;
	}

	/** In microseconds, like the database. So a time is the same before saving and after reading it back. */
	public Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	public LocalDate today() {
		return dateOf(now());
	}

	public LocalDate dateOf(Instant time) {
		return LocalDate.ofInstant(time, BUSINESS_ZONE);
	}

}
