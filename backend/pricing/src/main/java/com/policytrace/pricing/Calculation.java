package com.policytrace.pricing;

import java.math.BigDecimal;

/**
 * The inputs and result behind one amount, saved with every ledger entry. The result is the size of the
 * amount and is never negative. Whether it is a charge or a credit comes from the ledger entry.
 */
public sealed interface Calculation permits Proration, Percentage {

	/** The value before rounding, for display. */
	BigDecimal unrounded();

	/** Rounded once, to the cent, half up. */
	BigDecimal result();

	/** For people, for example: $1,825.00 x 200 / 365 days = $1,000.00 */
	String formula();

}
