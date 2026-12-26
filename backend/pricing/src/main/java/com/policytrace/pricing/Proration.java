package com.policytrace.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** A yearly price for part of the term: yearly price x days / days in term. */
public record Proration(BigDecimal yearlyPrice, int days, int termDays, LocalDate from, LocalDate to,
		BigDecimal unrounded, BigDecimal result) implements Calculation {

	public Proration {
		yearlyPrice = Money.notNegative(yearlyPrice, "The yearly price");
		Money.required(from, "The first day");
		Money.required(to, "The end date");
		if (days < 1 || days > termDays || days != ChronoUnit.DAYS.between(from, to)) {
			throw new IllegalArgumentException("The number of days does not match the dates.");
		}
		Money.checkResult(yearlyPrice.multiply(BigDecimal.valueOf(days)), BigDecimal.valueOf(termDays), unrounded,
				result);
	}

	/** From this date to the end of the term. */
	public static Proration of(BigDecimal yearlyPrice, Term term, LocalDate from) {
		BigDecimal price = Money.notNegative(yearlyPrice, "The yearly price");
		int days = Money.required(term, "The policy term").daysFrom(from);
		int termDays = term.days();

		BigDecimal product = price.multiply(BigDecimal.valueOf(days));
		BigDecimal divisor = BigDecimal.valueOf(termDays);
		return new Proration(price, days, termDays, from, term.end(), Money.withTenDecimals(product, divisor),
				Money.roundToCents(product, divisor));
	}

	@Override
	public String formula() {
		return Money.text(yearlyPrice) + " x " + days + " / " + termDays + " days = " + Money.text(result);
	}

}
