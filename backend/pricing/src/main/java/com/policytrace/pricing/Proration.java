package com.policytrace.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A yearly price for part of the term: yearly price x days / days in term. */
public record Proration(BigDecimal yearlyPrice, int days, int termDays, LocalDate from, LocalDate to,
		BigDecimal unrounded, BigDecimal result) implements Calculation {

	/** From this date to the end of the term. */
	public static Proration of(BigDecimal yearlyPrice, Term term, LocalDate from) {
		throw new UnsupportedOperationException("Milestone 2");
	}

	@Override
	public String formula() {
		throw new UnsupportedOperationException("Milestone 2");
	}

}
