package com.policytrace.pricing;

import java.math.BigDecimal;

/** A percentage of an amount, used for the early cancellation fee: 10% x $1,380.00 = $138.00 */
public record Percentage(BigDecimal percent, BigDecimal base, BigDecimal unrounded, BigDecimal result)
		implements Calculation {

	private static final BigDecimal HUNDRED = new BigDecimal("100");

	public Percentage {
		Money.required(percent, "The percentage");
		if (percent.signum() <= 0 || percent.compareTo(HUNDRED) > 0) {
			throw new IllegalArgumentException("The percentage must be above 0 and at most 100.");
		}
		base = Money.notNegative(base, "The base amount");
		Money.checkResult(percent.multiply(base), HUNDRED, unrounded, result);
	}

	public static Percentage of(BigDecimal percent, BigDecimal base) {
		BigDecimal product = Money.required(percent, "The percentage")
			.multiply(Money.required(base, "The base amount"));
		return new Percentage(percent, base, Money.withTenDecimals(product, HUNDRED),
				Money.roundToCents(product, HUNDRED));
	}

	@Override
	public String formula() {
		return percent.toPlainString() + "% x " + Money.text(base) + " = " + Money.text(result);
	}

}
