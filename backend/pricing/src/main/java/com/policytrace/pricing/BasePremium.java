package com.policytrace.pricing;

import java.math.BigDecimal;

/** The yearly price of the general liability coverage: sales / 1,000 x rate x limit factor (SPEC 3). */
public record BasePremium(BigDecimal annualSales, BigDecimal ratePerThousand, BigDecimal limitFactor,
		BigDecimal unrounded, BigDecimal yearlyPrice) {

	public static BasePremium of(BigDecimal annualSales, BusinessType type, CoverageLimit limit) {
		throw new UnsupportedOperationException("Milestone 2");
	}

	/** For people, for example: $500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00 */
	public String formula() {
		throw new UnsupportedOperationException("Milestone 2");
	}

}
