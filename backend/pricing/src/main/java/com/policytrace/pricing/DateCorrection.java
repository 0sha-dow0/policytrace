package com.policytrace.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Changing the date a coverage took effect: take back the latest charge, then charge again (SPEC 4.4). */
public record DateCorrection(Charge reversal, Charge rebill, BigDecimal difference) {

	/**
	 * @param latestCharge the latest charge still standing for this coverage, never an earlier one
	 * @throws IllegalArgumentException when the new date is outside the term, or is not a change
	 */
	public static DateCorrection of(Charge latestCharge, BigDecimal yearlyPrice, Term term, LocalDate newDate) {
		throw new UnsupportedOperationException("Milestone 2");
	}

}
