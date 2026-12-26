package com.policytrace.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Changing the date a coverage took effect: take back the latest charge, then charge again (SPEC 4.4). */
public record DateCorrection(Charge reversal, Charge rebill, BigDecimal difference) {

	public DateCorrection {
		Money.required(reversal, "The reversal");
		Money.required(rebill, "The rebill");
		if (!reversal.amount().add(rebill.amount()).equals(difference)) {
			throw new IllegalArgumentException("The difference is not the reversal plus the rebill.");
		}
	}

	/**
	 * @param latestCharge the latest charge still standing for this coverage, never an earlier one
	 * @throws IllegalArgumentException when the new date is outside the term, or is not a change
	 */
	public static DateCorrection of(Charge latestCharge, BigDecimal yearlyPrice, Term term, LocalDate newDate) {
		Money.required(latestCharge, "The latest charge");
		if (latestCharge.amount().signum() <= 0 || !(latestCharge.calculation() instanceof Proration before)) {
			throw new IllegalArgumentException("Only a charge for a number of days can be corrected.");
		}
		Proration after = Proration.of(yearlyPrice, term, newDate);
		// The yearly price is fixed when the policy is issued. Only the date may change.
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

}
