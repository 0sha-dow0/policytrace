package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** SPEC 3: sales / 1,000 x rate x limit factor, rounded once. */
class BasePremiumTest {

	@ParameterizedTest(name = "{1} with {0} of sales, {2}: {3}")
	@CsvSource(textBlock = """
			# SPEC 15
			500000.00, SHOP, ONE_MILLION, 1825.00
			500000.00, BAKERY, ONE_MILLION, 3650.00
			500000.00, RESTAURANT, ONE_MILLION, 7300.00
			500000.00, SHOP, TWO_MILLION, 2190.00
			500000.00, BAKERY, TWO_MILLION, 4380.00
			500000.00, RESTAURANT, TWO_MILLION, 8760.00
			# Exactly half a cent goes up: 1,825.365
			500100.00, SHOP, ONE_MILLION, 1825.37
			# Rounded only at the end: 438.005037. Rounding before the limit factor would give 438.00
			100001.15, SHOP, TWO_MILLION, 438.01
			# The lowest price: 0.0050005
			1.37, SHOP, ONE_MILLION, 0.01
			""")
	void pricesTheMainCover(BigDecimal sales, BusinessType type, CoverageLimit limit, BigDecimal expected) {
		assertEquals(expected, BasePremium.of(sales, type, limit).yearlyPrice());
	}

	@Test
	void explainsItself() {
		BasePremium premium = BasePremium.of(money("500000"), BusinessType.BAKERY, CoverageLimit.ONE_MILLION);

		assertEquals("$500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00", premium.formula());
		assertEquals(money("3650.0000000000"), premium.unrounded());
	}

	@Test
	void canBeRebuiltFromItsSavedFields() {
		// A database column can return 1.200 for 1.2.
		BasePremium saved = new BasePremium(money("500000.00"), money("7.300"), money("1.200"),
				money("4380.0000000000"), money("4380.00"));

		assertEquals(BasePremium.of(money("500000.00"), BusinessType.BAKERY, CoverageLimit.TWO_MILLION), saved);
		assertEquals("$500,000.00 / 1,000 x $7.30 x 1.2 = $4,380.00", saved.formula());
	}

	/** $1.36 of sales is 0.004964 a year. */
	@Test
	void refusesSalesThatAreTooLowToPrice() {
		refused("These sales are too low to price.",
				() -> BasePremium.of(money("1.36"), BusinessType.SHOP, CoverageLimit.ONE_MILLION));
		refused("These sales are too low to price.", () -> new BasePremium(money("1.36"), money("3.65"), money("1.0"),
				money("0.0049640000"), money("0.00")));
	}

	@Test
	void refusesBadInput() {
		refused("The sales amount must be above zero.",
				() -> BasePremium.of(money("0.00"), BusinessType.SHOP, CoverageLimit.ONE_MILLION));
		refused("The sales amount must be above zero.",
				() -> BasePremium.of(money("-1.00"), BusinessType.SHOP, CoverageLimit.ONE_MILLION));
		refused("The sales amount can have at most 2 decimals.",
				() -> BasePremium.of(money("100.005"), BusinessType.SHOP, CoverageLimit.ONE_MILLION));
		refused("The sales amount is missing.",
				() -> BasePremium.of(null, BusinessType.SHOP, CoverageLimit.ONE_MILLION));
		refused("The business type is missing.",
				() -> BasePremium.of(money("500000.00"), null, CoverageLimit.ONE_MILLION));
		refused("The coverage limit is missing.",
				() -> BasePremium.of(money("500000.00"), BusinessType.SHOP, null));
		refused("The result does not match the calculation.", () -> new BasePremium(money("500000.00"),
				money("7.30"), money("1.0"), money("3650.0000000000"), money("3651.00")));
	}

}
