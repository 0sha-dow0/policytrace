package com.policytrace.pricing;

import java.time.LocalDate;

/** The days a policy covers. The end date itself is not covered (SPEC 4.1). */
public record Term(LocalDate start, LocalDate end) {

	/** Every policy runs one year. */
	public static Term oneYearFrom(LocalDate start) {
		throw new UnsupportedOperationException("Milestone 2");
	}

	/** Actual days in the term: 365, or 366 when it includes Feb 29. */
	public int days() {
		throw new UnsupportedOperationException("Milestone 2");
	}

	/** Covered days from this date to the end of the term. */
	public int daysFrom(LocalDate from) {
		throw new UnsupportedOperationException("Milestone 2");
	}

	/** True from the start date up to the last covered day. */
	public boolean covers(LocalDate date) {
		throw new UnsupportedOperationException("Milestone 2");
	}

}
