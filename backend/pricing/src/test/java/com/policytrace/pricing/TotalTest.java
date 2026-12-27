package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class TotalTest {

	@Test
	void addsAmounts() {
		assertEquals(money("9125.00"), Total.of(List.of(money("7300.00"), money("1825.00"))));
		assertEquals(money("35.00"), Total.of(List.of(money("-1000.00"), money("1035.00"))));
		assertEquals(money("0.00"), Total.of(List.of()));
	}

	/** The running balance of the debrief scenario. */
	@Test
	void showsTheTotalAfterEachAmount() {
		assertEquals(List.of(money("1000.00"), money("0.00"), money("-1000.00"), money("35.00")),
				Total.running(List.of(money("1000.00"), money("-1000.00"), money("-1000.00"), money("1035.00"))));
		assertEquals(List.of(), Total.running(List.of()));
	}

	@Test
	void refusesWhatIsNotAnAmount() {
		refused("The amount can have at most 2 decimals.", () -> Total.of(List.of(money("0.005"))));
		refused("The amount is missing.", () -> Total.of(Arrays.asList((BigDecimal) null)));
		refused("The list of amounts is missing.", () -> Total.of(null));
		refused("The list of amounts is missing.", () -> Total.running(null));
	}

}
