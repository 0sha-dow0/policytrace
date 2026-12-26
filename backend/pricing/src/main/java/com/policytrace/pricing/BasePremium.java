package com.policytrace.pricing;

import java.math.BigDecimal;

/** The yearly price of the general liability coverage: sales / 1,000 x rate x limit factor (SPEC 3). */
public record BasePremium(BigDecimal annualSales, BigDecimal ratePerThousand, BigDecimal limitFactor,
		BigDecimal unrounded, BigDecimal yearlyPrice) {

	private static final BigDecimal THOUSAND = new BigDecimal("1000");

	/** Stripe takes no payment below this, so nobody could pay for such a policy. */
	private static final BigDecimal LOWEST_PRICE = new BigDecimal("0.50");

	public BasePremium {
		annualSales = Money.cents(Money.aboveZero(annualSales, "The sales amount"), "The sales amount");
		ratePerThousand = Money.cents(Money.aboveZero(ratePerThousand, "The rate"), "The rate");
		limitFactor = Money.decimals(Money.aboveZero(limitFactor, "The limit factor"), 1, "The limit factor");
		Money.checkResult(annualSales.multiply(ratePerThousand).multiply(limitFactor), THOUSAND, unrounded,
				yearlyPrice);
		if (yearlyPrice.compareTo(LOWEST_PRICE) < 0) {
			throw new IllegalArgumentException("These sales are too low to price.");
		}
	}

	/** For a new policy, at today's rates. */
	public static BasePremium of(BigDecimal annualSales, BusinessType type, CoverageLimit limit) {
		return of(annualSales, Money.required(type, "The business type").ratePerThousand(),
				Money.required(limit, "The coverage limit").factor());
	}

	/** For an existing policy, at the rate and factor saved on it. Later rate changes never affect it. */
	public static BasePremium of(BigDecimal annualSales, BigDecimal ratePerThousand, BigDecimal limitFactor) {
		BigDecimal product = Money.required(annualSales, "The sales amount")
			.multiply(Money.required(ratePerThousand, "The rate"))
			.multiply(Money.required(limitFactor, "The limit factor"));
		return new BasePremium(annualSales, ratePerThousand, limitFactor, Money.withTenDecimals(product, THOUSAND),
				Money.roundToCents(product, THOUSAND));
	}

	/** For people, for example: $500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00 */
	public String formula() {
		return Money.text(annualSales) + " / 1,000 x " + Money.text(ratePerThousand) + " x "
				+ limitFactor.toPlainString() + " = " + Money.text(yearlyPrice);
	}

}
