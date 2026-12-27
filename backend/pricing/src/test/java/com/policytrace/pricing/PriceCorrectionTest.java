package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.LEAP_TERM;
import static com.policytrace.pricing.TestValues.YEAR_2026;
import static com.policytrace.pricing.TestValues.chargeFrom;
import static com.policytrace.pricing.TestValues.day;
import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** SPEC 4.4, rule 5: take back the latest charge, then charge the same days at the right yearly price. */
class PriceCorrectionTest {

	/** The prices of SPEC 15 for $500,000 of sales. */
	@ParameterizedTest(name = "from {0} to {1} a year: {2}")
	@CsvSource(textBlock = """
			# Bakery, $1M limit, sales $600,000 instead of $500,000, and back
			3650.00, 4380.00, 730.00
			4380.00, 3650.00, -730.00
			# Restaurant or shop instead of bakery
			3650.00, 7300.00, 3650.00
			3650.00, 1825.00, -1825.00
			# $2M limit instead of $1M
			3650.00, 4380.00, 730.00
			# One cent
			3650.00, 3650.01, 0.01
			""")
	void theFullTermIsChargedAgain(String oldPrice, String newPrice, BigDecimal difference) {
		PriceCorrection correction = PriceCorrection.of(chargeFrom(oldPrice, "2026-01-01"), money(newPrice), YEAR_2026);

		assertEquals(money(oldPrice).negate(), correction.reversal().amount());
		assertEquals(money(newPrice), correction.rebill().amount());
		assertEquals(difference, correction.difference());
	}

	@Test
	void theReversalKeepsTheOldCalculationAndTheRebillKeepsTheDates() {
		PriceCorrection correction = PriceCorrection.of(chargeFrom("1825.00", "2026-06-15"), money("3650.00"),
				YEAR_2026);

		assertEquals("$1,825.00 x 200 / 365 days = $1,000.00", correction.reversal().calculation().formula());
		assertEquals("$3,650.00 x 200 / 365 days = $2,000.00", correction.rebill().calculation().formula());
	}

	@Test
	void aSecondCorrectionReversesTheRebillAndNotTheFirstCharge() {
		PriceCorrection first = PriceCorrection.of(chargeFrom("3650.00", "2026-01-01"), money("4380.00"), YEAR_2026);
		PriceCorrection second = PriceCorrection.of(first.rebill(), money("7300.00"), YEAR_2026);

		assertEquals(money("-4380.00"), second.reversal().amount());
		assertEquals(money("7300.00"), second.rebill().amount());
	}

	@Test
	void refusesTheSamePriceAndAPriceOfZero() {
		Charge latest = chargeFrom("3650.00", "2026-01-01");

		refused("The new yearly price is the same as the current one, so nothing changes.",
				() -> PriceCorrection.of(latest, money("3650.00"), YEAR_2026));
		refused("The new yearly price must be above zero.",
				() -> PriceCorrection.of(latest, money("0.00"), YEAR_2026));
		refused("The new yearly price is missing.", () -> PriceCorrection.of(latest, null, YEAR_2026));
	}

	@Test
	void refusesAChargeThatDoesNotBelongToThisTerm() {
		Charge latest = chargeFrom("3650.00", "2026-01-01");
		Charge fee = Charge.charge(Percentage.of(money("10"), money("1380.00")));

		refused("The latest charge was made for another policy term.",
				() -> PriceCorrection.of(latest, money("4380.00"), LEAP_TERM));
		refused("Only a charge for a number of days can be corrected.",
				() -> PriceCorrection.of(latest.reversed(), money("4380.00"), YEAR_2026));
		refused("Only a charge for a number of days can be corrected.",
				() -> PriceCorrection.of(fee, money("4380.00"), YEAR_2026));
		refused("The latest charge is missing.", () -> PriceCorrection.of(null, money("4380.00"), YEAR_2026));
	}

	@Test
	void refusesNumbersThatDoNotAddUp() {
		Charge charge = chargeFrom("3650.00", "2026-01-01");

		refused("The difference is not the reversal plus the rebill.",
				() -> new PriceCorrection(charge.reversed(), charge, money("0.01")));
	}

	/** Checked in whole cents, without the pricing classes. Dates and prices are corrected in any order. */
	@Test
	void afterAnyChainOfPriceAndDateCorrectionsTheTotalIsThePriceOfTheFinalValues() {
		for (long seed = 20_260_615; seed < 20_260_615 + 2_000; seed++) {
			Random random = new Random(seed);
			long price = cents(random);
			int day = random.nextInt(365);
			Charge latest = charge(price, day);
			BigDecimal total = latest.amount();
			for (int step = 1 + random.nextInt(10); step > 0; step--) {
				long newPrice = cents(random);
				int newDay = random.nextInt(365);
				if (random.nextBoolean() && newPrice != price) {
					price = newPrice;
					PriceCorrection correction = PriceCorrection.of(latest, BigDecimal.valueOf(price, 2), YEAR_2026);
					latest = correction.rebill();
					total = total.add(correction.difference());
				}
				else if (newDay != day) {
					day = newDay;
					DateCorrection correction = DateCorrection.of(latest, BigDecimal.valueOf(price, 2), YEAR_2026,
							day("2026-01-01").plusDays(day));
					latest = correction.rebill();
					total = total.add(correction.difference());
				}
			}
			long expected = (2 * price * (365 - day) + 365) / (2 * 365);
			assertEquals(BigDecimal.valueOf(expected, 2), total, "seed " + seed);
		}
	}

	private static long cents(Random random) {
		return 50 + random.nextInt(2_000_000);
	}

	private static Charge charge(long yearlyCents, int day) {
		return Charge.charge(
				Proration.of(BigDecimal.valueOf(yearlyCents, 2), YEAR_2026, day("2026-01-01").plusDays(day)));
	}

}
