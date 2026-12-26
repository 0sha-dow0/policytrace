package com.policytrace.pricing;

import java.math.BigDecimal;

/** The most the policy pays out, and how much it changes the price (SPEC 3). */
public enum CoverageLimit {

	ONE_MILLION("1000000.00", "1.0"), TWO_MILLION("2000000.00", "1.2");

	private final BigDecimal amount;

	private final BigDecimal factor;

	CoverageLimit(String amount, String factor) {
		this.amount = new BigDecimal(amount);
		this.factor = new BigDecimal(factor);
	}

	public BigDecimal amount() {
		return amount;
	}

	public BigDecimal factor() {
		return factor;
	}

}
