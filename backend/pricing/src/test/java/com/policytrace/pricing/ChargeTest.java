package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.YEAR_2026;
import static com.policytrace.pricing.TestValues.day;
import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ChargeTest {

	private final Proration thousand = Proration.of(money("1825.00"), YEAR_2026, day("2026-06-15"));

	@Test
	void theSignSaysWhoGetsTheMoney() {
		assertEquals(money("1000.00"), Charge.charge(thousand).amount());
		assertEquals(money("-1000.00"), Charge.credit(thousand).amount());
	}

	@Test
	void aReversalIsTheExactOppositeWithTheSameCalculation() {
		assertEquals(new Charge(money("-1000.00"), thousand), Charge.charge(thousand).reversed());
		assertEquals(new Charge(money("1000.00"), thousand), Charge.credit(thousand).reversed());
	}

	@Test
	void theSizeAlwaysEqualsTheResultOfTheCalculation() {
		refused("The amount does not match its calculation.", () -> new Charge(money("999.99"), thousand));
		refused("The amount does not match its calculation.", () -> new Charge(money("-1000.01"), thousand));
		refused("The amount can have at most 2 decimals.", () -> new Charge(money("1000.001"), thousand));
	}

	@Test
	void refusesMissingValues() {
		refused("The amount is missing.", () -> new Charge(null, thousand));
		refused("The calculation is missing.", () -> new Charge(money("1000.00"), null));
		refused("The calculation is missing.", () -> Charge.charge(null));
		refused("The calculation is missing.", () -> Charge.credit(null));
	}

}
