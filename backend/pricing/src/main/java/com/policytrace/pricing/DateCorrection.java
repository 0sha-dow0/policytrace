package com.policytrace.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Changing the date a coverage took effect: take back the latest charge, then charge again (SPEC 4.4). */
public record DateCorrection(Charge reversal, Charge rebill, BigDecimal difference) {

	public DateCorrection {
		checkDifference(reversal, rebill, difference);
	}

	/**
	 * @param latestCharge the latest charge still standing for this coverage, never an earlier one
	 * @throws IllegalArgumentException when the new date is outside the term, or is not a change
	 */
	public static DateCorrection of(Charge latestCharge, BigDecimal yearlyPrice, Term term, LocalDate newDate) {
		Proration before = daysOf(latestCharge);
		Proration after = Proration.of(yearlyPrice, term, newDate);
		// Only the date may change here. Another price is a PriceCorrection.
		if (!before.yearlyPrice().equals(after.yearlyPrice()) || before.termDays() != after.termDays()
				|| !before.to().equals(after.to())) {
			throw new IllegalArgumentException(
					"The latest charge was made for another yearly price or another policy term.");
		}
		if (before.from().equals(newDate)) {
			throw new IllegalArgumentException("The new date is the same as the current one, so nothing changes.");
		}
		Charge reversal = latestCharge.reversed();
		Charge rebill = Charge.charge(after);
		return new DateCorrection(reversal, rebill, reversal.amount().add(rebill.amount()));
	}

	static void checkDifference(Charge reversal, Charge rebill, BigDecimal difference) {
		Money.required(reversal, "The reversal");
		Money.required(rebill, "The rebill");
		if (!reversal.amount().add(rebill.amount()).equals(difference)) {
			throw new IllegalArgumentException("The difference is not the reversal plus the rebill.");
		}
	}

	/** The days and the price behind a charge. A credit or a fee has none that can be corrected. */
	static Proration daysOf(Charge latestCharge) {
		Money.required(latestCharge, "The latest charge");
		if (latestCharge.amount().signum() <= 0 || !(latestCharge.calculation() instanceof Proration days)) {
			throw new IllegalArgumentException("Only a charge for a number of days can be corrected.");
		}
		return days;
	}

}
