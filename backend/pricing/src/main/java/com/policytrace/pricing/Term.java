package com.policytrace.pricing;

import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.ChronoUnit;

/** The days a policy covers. The end date itself is not covered (SPEC 4.1). */
public record Term(LocalDate start, LocalDate end) {

	public Term {
		Money.required(start, "The start date");
		Money.required(end, "The end date");
		if (!end.equals(oneYearAfter(start))) {
			throw new IllegalArgumentException("A policy runs one year. From " + start + " it must end on "
					+ oneYearAfter(start) + ", not on " + end + ".");
		}
	}

	/** Every policy runs one year. */
	public static Term oneYearFrom(LocalDate start) {
		return new Term(start, oneYearAfter(Money.required(start, "The start date")));
	}

	/** From Feb 29, Java's plusYears gives Feb 28. We end on Mar 1, so the term has its 366 days. */
	private static LocalDate oneYearAfter(LocalDate start) {
		boolean feb29 = start.getMonth() == Month.FEBRUARY && start.getDayOfMonth() == 29;
		return feb29 ? start.plusYears(1).plusDays(1) : start.plusYears(1);
	}

	/** Actual days in the term: 365, or 366 when it includes Feb 29. */
	public int days() {
		return (int) ChronoUnit.DAYS.between(start, end);
	}

	/**
	 * Covered days from this date to the end of the term.
	 *
	 * @throws IllegalArgumentException when the date is not a covered day
	 */
	public int daysFrom(LocalDate from) {
		checkCovers(from);
		return (int) ChronoUnit.DAYS.between(from, end);
	}

	/** True from the start date up to the last covered day. */
	public boolean covers(LocalDate date) {
		Money.required(date, "The date");
		return !date.isBefore(start) && date.isBefore(end);
	}

	void checkCovers(LocalDate date) {
		if (!covers(date)) {
			throw new IllegalArgumentException(date + " is outside the policy term. The covered days are " + start
					+ " to " + end.minusDays(1) + ".");
		}
	}

}
