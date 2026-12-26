package com.policytrace.pricing;

import java.math.BigDecimal;

/** A signed amount with its calculation. Positive: the customer owes it. Negative: a credit. */
public record Charge(BigDecimal amount, Calculation calculation) {

	public Charge {
		amount = Money.cents(amount, "The amount");
		Money.required(calculation, "The calculation");
		if (!amount.abs().equals(calculation.result())) {
			throw new IllegalArgumentException("The amount does not match its calculation.");
		}
	}

	public static Charge charge(Calculation calculation) {
		return new Charge(Money.required(calculation, "The calculation").result(), calculation);
	}

	public static Charge credit(Calculation calculation) {
		return charge(calculation).reversed();
	}

	/** The exact opposite, with the same calculation. */
	public Charge reversed() {
		return new Charge(amount.negate(), calculation);
	}

}
