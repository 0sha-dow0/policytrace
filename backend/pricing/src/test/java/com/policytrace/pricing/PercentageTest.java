package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PercentageTest {

	@ParameterizedTest(name = "{0}% of {1} is {2}")
	@CsvSource(textBlock = """
			# The cancellation fee
			10, 1380.00, 138.00
			# Exactly half a cent goes up: 138.005 and 0.005
			10, 1380.05, 138.01
			10, 0.05, 0.01
			10, 0.04, 0.00
			""")
	void takesAPercentage(BigDecimal percent, BigDecimal base, BigDecimal expected) {
		assertEquals(expected, Percentage.of(percent, base).result());
	}

	/** Rounding the shown value again would give one cent too much. */
	@Test
	void neverRoundsTheShownValueAgain() {
		Percentage percentage = Percentage.of(money("9.99999999999"), money("0.05"));

		assertEquals(money("0.0050000000"), percentage.unrounded());
		assertEquals(money("0.00"), percentage.result());
	}

	@Test
	void explainsItself() {
		assertEquals("10% x $1,380.00 = $138.00", Percentage.of(money("10"), money("1380.00")).formula());
	}

	@Test
	void canBeRebuiltFromItsSavedFields() {
		Percentage saved = new Percentage(money("10"), money("1380.00"), money("138.0000000000"), money("138.00"));

		assertEquals(Percentage.of(money("10"), money("1380")), saved);
	}

	@Test
	void refusesBadInput() {
		refused("The percentage is missing.", () -> Percentage.of(null, money("1380.00")));
		refused("The percentage must be above 0 and at most 100.", () -> Percentage.of(money("0"), money("1380.00")));
		refused("The percentage must be above 0 and at most 100.", () -> Percentage.of(money("101"), money("1380.00")));
		refused("The base amount is missing.", () -> Percentage.of(money("10"), null));
		refused("The base amount cannot be negative.", () -> Percentage.of(money("10"), money("-1380.00")));
		refused("The result does not match the calculation.",
				() -> new Percentage(money("10"), money("1380.00"), money("138.0000000000"), money("137.00")));
	}

}
