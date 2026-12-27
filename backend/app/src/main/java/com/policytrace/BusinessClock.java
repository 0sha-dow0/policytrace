package com.policytrace;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

/** The only place that asks for the current time. "Today" is the date in US Pacific time, exact times are UTC. */
@Component
public class BusinessClock {

	private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Los_Angeles");

	private final Clock clock;

	/** Only set while demo data is loaded, and only for the thread that loads it. */
	private final ThreadLocal<LocalDate> storyDay = new ThreadLocal<>();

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
		LocalDate day = storyDay.get();
		return day == null ? dateOf(now()) : day;
	}

	/**
	 * When money moved or a document was signed, as people see it. The same as {@link #now()}, except while demo data
	 * is loaded: then it is noon on the day of the story.
	 */
	public Instant shownTime() {
		LocalDate day = storyDay.get();
		return day == null ? now() : day.atTime(LocalTime.NOON).atZone(BUSINESS_ZONE).toInstant();
	}

	/** Runs the work as if it were done on this day. For demo data. {@link #now()} stays the real time. */
	public <T> T on(LocalDate day, Supplier<T> work) {
		storyDay.set(day);
		try {
			return work.get();
		}
		finally {
			storyDay.remove();
		}
	}

	public LocalDate dateOf(Instant time) {
		return LocalDate.ofInstant(time, BUSINESS_ZONE);
	}

}
