package com.policytrace.pricing;

import java.math.BigDecimal;

/** A percentage of an amount, used for the early cancellation fee: 10% x $1,380.00 = $138.00 */
public record Percentage(BigDecimal percent, BigDecimal base, BigDecimal unrounded, BigDecimal result)
		implements Calculation {

	public static Percentage of(BigDecimal percent, BigDecimal base) {
		throw new UnsupportedOperationException("Milestone 2");
	}

	@Override
	public String formula() {
		throw new UnsupportedOperationException("Milestone 2");
	}

}
