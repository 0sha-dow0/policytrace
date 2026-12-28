package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Sales / 1,000 x rate x limit factor, rounded once. */
class BasePremiumTest {

	@ParameterizedTest(name = "{1} with {0} of sales, {2}: {3}")
	@CsvSource(textBlock = """
			# Reference examples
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
			# The lowest price is $0.50, and the rounded price decides: 0.50005, 0.4964 and 0.495013
			137.00, SHOP, ONE_MILLION, 0.50
			136.00, SHOP, ONE_MILLION, 0.50
			135.62, SHOP, ONE_MILLION, 0.50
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

	/** A policy stores the sales, the rate, the factor and the price, not the value before rounding. */
	@Test
	void canBeRebuiltFromWhatThePolicyStores() {
		BasePremium rebuilt = BasePremium.of(money("500000.00"), money("7.30"), money("1.0"));

		assertEquals(money("3650.00"), rebuilt.yearlyPrice());
		assertEquals("$500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00", rebuilt.formula());
		assertEquals(BasePremium.of(money("500000.00"), BusinessType.BAKERY, CoverageLimit.ONE_MILLION), rebuilt);
		assertEquals(rebuilt, BasePremium.of(money("500000"), money("7.3"), money("1")));
	}

	/** Sold when the bakery rate was $7.00 and the $2M factor was 1.1. */
	@Test
	void keepsTheOldPriceAfterARateChange() {
		BasePremium old = BasePremium.of(money("500000.00"), money("7.00"), money("1.1"));

		assertEquals(money("3850.00"), old.yearlyPrice());
		assertEquals("$500,000.00 / 1,000 x $7.00 x 1.1 = $3,850.00", old.formula());
	}

	/** $135.61 of sales is 0.4949765 a year, so $0.49. Stripe cannot take that. */
	@Test
	void refusesSalesThatAreTooLowToPrice() {
		refused("These sales are too low to price.",
				() -> BasePremium.of(money("135.61"), BusinessType.SHOP, CoverageLimit.ONE_MILLION));
		refused("These sales are too low to price.", () -> new BasePremium(money("135.61"), money("3.65"),
				money("1.0"), money("0.4949765000"), money("0.49")));
		refused("These sales are too low to price.",
				() -> BasePremium.of(money("0.01"), BusinessType.SHOP, CoverageLimit.ONE_MILLION));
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
		refused("The rate is missing.", () -> BasePremium.of(money("500000.00"), null, money("1.0")));
		refused("The rate must be above zero.",
				() -> BasePremium.of(money("500000.00"), money("-7.30"), money("1.0")));
		refused("The limit factor is missing.", () -> BasePremium.of(money("500000.00"), money("7.30"), null));
		refused("The limit factor must be above zero.",
				() -> BasePremium.of(money("500000.00"), money("7.30"), money("0")));
		refused("The result does not match the calculation.", () -> new BasePremium(money("500000.00"),
				money("7.30"), money("1.0"), money("3650.0000000000"), money("3651.00")));
	}

}
