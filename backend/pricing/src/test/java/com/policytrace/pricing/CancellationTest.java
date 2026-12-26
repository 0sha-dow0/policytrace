package com.policytrace.pricing;

import static com.policytrace.pricing.CancelledBy.CUSTOMER;
import static com.policytrace.pricing.CancelledBy.INSURER;
import static com.policytrace.pricing.TestValues.YEAR_2026;
import static com.policytrace.pricing.TestValues.day;
import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.policytrace.pricing.AccountSummary.Line;
import com.policytrace.pricing.AccountSummary.LineState;
import com.policytrace.pricing.Cancellation.Covered;
import com.policytrace.pricing.Cancellation.CoverageCredit;

/** SPEC 4.6: the unused days go back to the customer, minus the fee when the customer asked. */
class CancellationTest {

	private static final Covered BASE = new Covered(1, money("3650.00"), day("2026-01-01"));

	private static final Covered ADD_ON = new Covered(2, money("1825.00"), day("2026-06-15"));

	private static final Covered LIQUOR = new Covered(3, money("1200.00"), day("2026-01-01"));

	@Test
	void theInsurerCancels() {
		Cancellation cancellation = cancel("2026-10-01", INSURER, BASE, ADD_ON);

		assertEquals(List.of(money("-920.00"), money("-460.00")), amounts(cancellation));
		assertEquals(Optional.empty(), cancellation.fee());
		assertEquals(money("-1380.00"), cancellation.total());
	}

	@Test
	void theCustomerAsks() {
		Cancellation cancellation = cancel("2026-10-01", CUSTOMER, BASE, ADD_ON);

		assertEquals(List.of(money("-920.00"), money("-460.00")), amounts(cancellation));
		assertEquals(money("138.00"), cancellation.fee().orElseThrow().amount());
		assertEquals(money("-1242.00"), cancellation.total());
	}

	@Test
	void everyLineExplainsItself() {
		Cancellation cancellation = cancel("2026-10-01", CUSTOMER, BASE, ADD_ON);

		assertEquals(1, cancellation.credits().get(0).coverageId());
		assertEquals("$3,650.00 x 92 / 365 days = $920.00",
				cancellation.credits().get(0).charge().calculation().formula());
		assertEquals(2, cancellation.credits().get(1).coverageId());
		assertEquals("$1,825.00 x 92 / 365 days = $460.00",
				cancellation.credits().get(1).charge().calculation().formula());
		assertEquals("10% x $1,380.00 = $138.00", cancellation.fee().orElseThrow().calculation().formula());
	}

	/** The exact credits, 3,610.00 and 1,186.849..., would give a fee of 479.68. */
	@Test
	void theFeeIsTakenFromTheRoundedCredits() {
		Cancellation cancellation = cancel("2026-01-05", CUSTOMER, BASE, LIQUOR);

		assertEquals(List.of(money("-3610.00"), money("-1186.85")), amounts(cancellation));
		assertEquals("10% x $4,796.85 = $479.69", cancellation.fee().orElseThrow().calculation().formula());
		assertEquals(money("-4317.16"), cancellation.total());
	}

	@Test
	void theFeeCountsOnlyCoverageThatHasStarted() {
		Cancellation cancellation = cancel("2026-03-01", CUSTOMER, BASE, ADD_ON);

		assertEquals(List.of(money("-3060.00"), money("-1000.00")), amounts(cancellation));
		assertEquals("10% x $3,060.00 = $306.00", cancellation.fee().orElseThrow().calculation().formula());
		assertEquals(money("-3754.00"), cancellation.total());

		// The add-on is not paid yet, so its $1,000.00 is still open.
		AccountSummary account = AccountSummary.of(List.of(new Line(money("3650.00"), LineState.SETTLED),
				new Line(money("1000.00"), LineState.OPEN), new Line(cancellation.total(), LineState.OPEN)),
				money("3650.00"), money("0.00"));
		assertEquals(money("2754.00"), account.credit());
	}

	/** On Jun 15 not one day of the add-on is used. On Jun 16 one day is. */
	@Test
	void aCoverageHasStartedTheDayAfterItsEffectiveDate() {
		Cancellation onItsFirstDay = cancel("2026-06-15", CUSTOMER, BASE, ADD_ON);
		assertEquals(List.of(money("-2000.00"), money("-1000.00")), amounts(onItsFirstDay));
		assertEquals("10% x $2,000.00 = $200.00", onItsFirstDay.fee().orElseThrow().calculation().formula());

		Cancellation oneDayLater = cancel("2026-06-16", CUSTOMER, BASE, ADD_ON);
		assertEquals(List.of(money("-1990.00"), money("-995.00")), amounts(oneDayLater));
		assertEquals("10% x $2,985.00 = $298.50", oneDayLater.fee().orElseThrow().calculation().formula());
	}

	/** The main cover gives back 0.0027, so $0.00, and the add-on has not started. */
	@Test
	void thereIsNoFeeWhenOnlyCoverageThatHasNotStartedGivesMoneyBack() {
		Covered tiny = new Covered(1, money("1.00"), day("2026-01-01"));
		Covered lastDay = new Covered(2, money("1825.00"), day("2026-12-31"));
		Cancellation cancellation = cancel("2026-12-31", CUSTOMER, tiny, lastDay);

		assertEquals(List.of(money("-5.00")), amounts(cancellation));
		assertEquals(Optional.empty(), cancellation.fee());
		assertEquals(money("-5.00"), cancellation.total());
	}

	@Test
	void onTheStartDateEverythingGoesBackWithoutAFee() {
		for (CancelledBy who : CancelledBy.values()) {
			Cancellation cancellation = cancel("2026-01-01", who, BASE, ADD_ON);

			assertEquals(List.of(money("-3650.00"), money("-1000.00")), amounts(cancellation));
			assertEquals(Optional.empty(), cancellation.fee());
			assertEquals(money("-4650.00"), cancellation.total());
		}
	}

	@Test
	void oneDayLaterTheFeeApplies() {
		Cancellation cancellation = cancel("2026-01-02", CUSTOMER, BASE);

		assertEquals(List.of(money("-3640.00")), amounts(cancellation));
		assertEquals(money("364.00"), cancellation.fee().orElseThrow().amount());
		assertEquals(money("-3276.00"), cancellation.total());
	}

	@Test
	void onTheLastCoveredDayOneDayGoesBack() {
		Cancellation cancellation = cancel("2026-12-31", CUSTOMER, BASE, ADD_ON);

		assertEquals(List.of(money("-10.00"), money("-5.00")), amounts(cancellation));
		assertEquals(money("1.50"), cancellation.fee().orElseThrow().amount());
		assertEquals(money("-13.50"), cancellation.total());
	}

	@Test
	void onTheEndDateNothingIsLeftToGiveBack() {
		assertEquals(new Cancellation(List.of(), Optional.empty(), money("0.00")),
				cancel("2027-01-01", CUSTOMER, BASE, ADD_ON));
	}

	/** Cancelled Mar 1, before the add-on starts on Jun 15: only its own 200 days go back, not 306. */
	@Test
	void aCoverageThatHasNotStartedGoesBackInFull() {
		Cancellation cancellation = cancel("2026-03-01", INSURER, BASE, ADD_ON);

		assertEquals(List.of(money("-3060.00"), money("-1000.00")), amounts(cancellation));
		assertEquals("$1,825.00 x 200 / 365 days = $1,000.00",
				cancellation.credits().get(1).charge().calculation().formula());
	}

	@Test
	void thereIsNoLineOfZeroDollars() {
		// One day of $1.00 a year is 0.0027, and 10% of $0.04 is 0.004.
		Covered tiny = new Covered(1, money("1.00"), day("2026-01-01"));
		Covered small = new Covered(1, money("14.60"), day("2026-01-01"));

		assertEquals(List.of(), cancel("2026-12-31", INSURER, tiny).credits());
		assertEquals(List.of(money("-0.04")), amounts(cancel("2026-12-31", CUSTOMER, small)));
		assertEquals(Optional.empty(), cancel("2026-12-31", CUSTOMER, small).fee());
	}

	@Test
	void refusesBadInput() {
		refused("2025-12-31 is outside the policy term. A policy can be cancelled from 2026-01-01 to 2027-01-01.",
				() -> cancel("2025-12-31", INSURER, BASE));
		refused("2027-01-02 is outside the policy term. A policy can be cancelled from 2026-01-01 to 2027-01-01.",
				() -> cancel("2027-01-02", INSURER, BASE));
		refused("2025-12-31 is outside the policy term. The covered days are 2026-01-01 to 2026-12-31.",
				() -> cancel("2026-10-01", INSURER, new Covered(1, money("3650.00"), day("2025-12-31"))));
		refused("The same coverage is in the list twice.", () -> cancel("2026-10-01", INSURER, BASE, BASE));
		refused("A policy needs at least one coverage.", () -> cancel("2026-10-01", INSURER));
		refused("The list of coverages is missing.",
				() -> Cancellation.of(YEAR_2026, day("2026-10-01"), INSURER, null));
		refused("The policy term is missing.",
				() -> Cancellation.of(null, day("2026-10-01"), INSURER, List.of(BASE)));
		refused("The cancellation date is missing.", () -> Cancellation.of(YEAR_2026, null, INSURER, List.of(BASE)));
		refused("Who cancelled is missing.",
				() -> Cancellation.of(YEAR_2026, day("2026-10-01"), null, List.of(BASE)));
		refused("The yearly price cannot be negative.", () -> new Covered(1, money("-1.00"), day("2026-01-01")));
		refused("The effective date is missing.", () -> new Covered(1, money("1.00"), null));
	}

	private static Cancellation cancel(String date, CancelledBy who, Covered... coverages) {
		return Cancellation.of(YEAR_2026, day(date), who, List.of(coverages));
	}

	private static List<BigDecimal> amounts(Cancellation cancellation) {
		return cancellation.credits().stream().map(CoverageCredit::charge).map(Charge::amount).toList();
	}

}
