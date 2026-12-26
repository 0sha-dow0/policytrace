package com.policytrace;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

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

	public Instant now() {
		return clock.instant();
	}

	public LocalDate today() {
		return LocalDate.ofInstant(now(), BUSINESS_ZONE);
	}

}
