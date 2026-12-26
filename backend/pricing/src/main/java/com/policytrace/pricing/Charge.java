package com.policytrace.pricing;

import java.math.BigDecimal;

/** A signed amount with its calculation. Positive: the customer owes it. Negative: a credit. */
public record Charge(BigDecimal amount, Calculation calculation) {

	public static Charge charge(Calculation calculation) {
		throw new UnsupportedOperationException("Milestone 2");
	}

	public static Charge credit(Calculation calculation) {
		throw new UnsupportedOperationException("Milestone 2");
	}

	/** The exact opposite, with the same calculation. */
	public Charge reversed() {
		throw new UnsupportedOperationException("Milestone 2");
	}

}
