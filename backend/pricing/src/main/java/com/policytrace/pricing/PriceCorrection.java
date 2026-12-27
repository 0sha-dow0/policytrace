package com.policytrace.pricing;

import java.math.BigDecimal;

/**
 * Changing the yearly price of a coverage, because the sales, the business type or the limit were wrong: take back
 * the latest charge, then charge the same days again (SPEC 4.4).
 */
public record PriceCorrection(Charge reversal, Charge rebill, BigDecimal difference) {

	public PriceCorrection {
		DateCorrection.checkDifference(reversal, rebill, difference);
	}

	/**
	 * @param latestCharge the latest charge still standing for this coverage, never an earlier one
	 * @throws IllegalArgumentException when the new price is not a change
	 */
	public static PriceCorrection of(Charge latestCharge, BigDecimal newYearlyPrice, Term term) {
		Proration before = DateCorrection.daysOf(latestCharge);
		if (before.termDays() != Money.required(term, "The policy term").days() || !before.to().equals(term.end())) {
			throw new IllegalArgumentException("The latest charge was made for another policy term.");
		}
		Proration after = Proration.of(Money.aboveZero(newYearlyPrice, "The new yearly price"), term, before.from());
		if (before.yearlyPrice().equals(after.yearlyPrice())) {
			throw new IllegalArgumentException(
					"The new yearly price is the same as the current one, so nothing changes.");
		}
		Charge reversal = latestCharge.reversed();
		Charge rebill = Charge.charge(after);
		return new PriceCorrection(reversal, rebill, reversal.amount().add(rebill.amount()));
	}

}
