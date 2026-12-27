package com.policytrace.pricing;

import java.math.BigDecimal;
import java.util.Collection;

/** The sum of some amounts. It is here so that no other module calculates with money. */
public final class Total {

	private Total() {
	}

	/** Zero for an empty list. Credits are below zero, so the sum can be too. */
	public static BigDecimal of(Collection<BigDecimal> amounts) {
		BigDecimal total = Money.ZERO;
		for (BigDecimal amount : Money.required(amounts, "The list of amounts")) {
			total = total.add(Money.cents(amount, "The amount"));
		}
		return total;
	}

}
