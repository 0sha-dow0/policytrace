package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.policytrace.pricing.RefundPlan.Paid;
import com.policytrace.pricing.RefundPlan.Part;

/** Where the money goes back to (SPEC 4.8). */
class RefundPlanTest {

	@Test
	void aCardCanTakeWhatWasPaidMinusWhatWentBack() {
		List<Paid> payments = List.of(paid(1, "visa", "3650.00", "0.00"), paid(2, "mastercard", "1000.00", "250.00"),
				paid(3, "visa", "35.00", "35.00"));

		assertEquals(Map.of("visa", money("3650.00"), "mastercard", money("750.00")), RefundPlan.canTake(payments));
		assertEquals(List.of("visa", "mastercard"), List.copyOf(RefundPlan.canTake(payments).keySet()),
				"in the order they were first used");
	}

	@Test
	void oneCardIsFilledFromTheOldestPaymentOn() {
		List<Paid> payments = List.of(paid(1, "visa", "1000.00", "400.00"), paid(2, "mastercard", "5000.00", "0.00"),
				paid(3, "visa", "500.00", "0.00"), paid(4, "visa", "500.00", "0.00"));

		assertEquals(List.of(part(1, "visa", "600.00"), part(3, "visa", "500.00")),
				RefundPlan.toOneCard(payments, "visa", money("1100.00")));
		assertEquals(List.of(part(1, "visa", "600.00"), part(3, "visa", "500.00"), part(4, "visa", "500.00")),
				RefundPlan.toOneCard(payments, "visa", money("1600.00")), "all it can take");
	}

	@Test
	void aPaymentThatWentBackCompletelyIsSkipped() {
		List<Paid> payments = List.of(paid(1, "visa", "100.00", "100.00"), paid(2, "visa", "50.00", "0.00"));

		assertEquals(List.of(part(2, "visa", "50.00")), RefundPlan.toOneCard(payments, "visa", money("50.00")));
	}

	@Test
	void oneCardNeverTakesACentMoreThanItCan() {
		List<Paid> payments = List.of(paid(1, "visa", "100.00", "0.00"), paid(2, "mastercard", "900.00", "0.00"));

		refused("The refund is more than can go back.",
				() -> RefundPlan.toOneCard(payments, "visa", money("100.01")));
		refused("The refund is more than can go back.", () -> RefundPlan.toOneCard(payments, "amex", money("1.00")));
		refused("The refund must be above zero.", () -> RefundPlan.toOneCard(payments, "visa", money("0.00")));
	}

	@Test
	void aSplitFillsTheCardThatCanTakeMostFirst() {
		List<Paid> payments = List.of(paid(1, "visa", "300.00", "0.00"), paid(2, "mastercard", "1000.00", "0.00"),
				paid(3, "visa", "400.00", "0.00"), paid(4, "amex", "200.00", "0.00"));

		assertEquals(
				List.of(part(2, "mastercard", "1000.00"), part(1, "visa", "300.00"), part(3, "visa", "200.00")),
				RefundPlan.split(payments, money("1500.00")));
	}

	@Test
	void whenTwoCardsCanTakeTheSameTheOneUsedFirstIsFilledFirst() {
		List<Paid> payments = List.of(paid(1, "visa", "100.00", "0.00"), paid(2, "mastercard", "100.00", "0.00"));

		assertEquals(List.of(part(1, "visa", "100.00"), part(2, "mastercard", "50.00")),
				RefundPlan.split(payments, money("150.00")));
	}

	@Test
	void moreThanWasPaidCanNeverGoBack() {
		List<Paid> payments = List.of(paid(1, "visa", "100.00", "0.00"), paid(2, "mastercard", "100.00", "0.01"));

		refused("The refund is more than can go back.", () -> RefundPlan.split(payments, money("200.00")));
		refused("More went back than was paid.", () -> paid(1, "visa", "100.00", "100.01"));
	}

	private static Paid paid(long id, String card, String amount, String returned) {
		return new Paid(id, card, money(amount), money(returned));
	}

	private static Part part(long id, String card, String amount) {
		return new Part(id, card, money(amount));
	}

}
