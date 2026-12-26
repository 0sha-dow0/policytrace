package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.LEAP_TERM;
import static com.policytrace.pricing.TestValues.YEAR_2026;
import static com.policytrace.pricing.TestValues.chargeFrom;
import static com.policytrace.pricing.TestValues.day;
import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** SPEC 4.4: take back the latest charge, then charge again for the right date. */
class DateCorrectionTest {

	@ParameterizedTest(name = "{0} a year, from {1} to {2}: {5}")
	@CsvSource(textBlock = """
			# SPEC 4.4 and 15
			1825.00, 2026-06-15, 2026-06-08, -1000.00, 1035.00, 35.00
			1200.00, 2026-06-15, 2026-06-08, -657.53, 680.55, 23.02
			1200.00, 2026-06-15, 2026-06-20, -657.53, 641.10, -16.43
			# The other dates of SPEC 15
			1825.00, 2026-06-15, 2026-06-20, -1000.00, 975.00, -25.00
			1825.00, 2026-06-15, 2026-06-10, -1000.00, 1025.00, 25.00
			# To the first and the last covered day
			1825.00, 2026-06-15, 2026-01-01, -1000.00, 1825.00, 825.00
			1825.00, 2026-06-15, 2026-12-31, -1000.00, 5.00, -995.00
			""")
	void reversesAndRebills(String yearlyPrice, String oldDate, LocalDate newDate, BigDecimal reversal,
			BigDecimal rebill, BigDecimal difference) {
		DateCorrection correction = DateCorrection.of(chargeFrom(yearlyPrice, oldDate), money(yearlyPrice), YEAR_2026,
				newDate);

		assertEquals(reversal, correction.reversal().amount());
		assertEquals(rebill, correction.rebill().amount());
		assertEquals(difference, correction.difference());
	}

	@Test
	void theReversalKeepsTheOldCalculationAndTheRebillShowsTheNewOne() {
		DateCorrection correction = DateCorrection.of(chargeFrom("1825.00", "2026-06-15"), money("1825.00"), YEAR_2026,
				day("2026-06-08"));

		assertEquals("$1,825.00 x 200 / 365 days = $1,000.00", correction.reversal().calculation().formula());
		assertEquals("$1,825.00 x 207 / 365 days = $1,035.00", correction.rebill().calculation().formula());
	}

	@Test
	void aSecondCorrectionReversesTheRebillAndNotTheFirstCharge() {
		Charge first = chargeFrom("1825.00", "2026-06-15");
		DateCorrection toJun8 = DateCorrection.of(first, money("1825.00"), YEAR_2026, day("2026-06-08"));
		DateCorrection toJun10 = DateCorrection.of(toJun8.rebill(), money("1825.00"), YEAR_2026, day("2026-06-10"));

		assertEquals(money("-1035.00"), toJun10.reversal().amount());
		assertEquals(money("1025.00"), toJun10.rebill().amount());
		assertEquals(money("-10.00"), toJun10.difference());
		assertEquals(money("1025.00"), first.amount().add(toJun8.difference()).add(toJun10.difference()));
	}

	@Test
	void refusesADateThatIsNoChangeOrOutsideTheTerm() {
		Charge latest = chargeFrom("1825.00", "2026-06-15");

		refused("The new date is the same as the current one, so nothing changes.",
				() -> DateCorrection.of(latest, money("1825.00"), YEAR_2026, day("2026-06-15")));
		refused("2025-12-31 is outside the policy term. The covered days are 2026-01-01 to 2026-12-31.",
				() -> DateCorrection.of(latest, money("1825.00"), YEAR_2026, day("2025-12-31")));
		refused("2027-01-01 is outside the policy term. The covered days are 2026-01-01 to 2026-12-31.",
				() -> DateCorrection.of(latest, money("1825.00"), YEAR_2026, day("2027-01-01")));
		refused("The date is missing.", () -> DateCorrection.of(latest, money("1825.00"), YEAR_2026, null));
	}

	@Test
	void refusesAChargeThatDoesNotBelongToThisCoverage() {
		Charge latest = chargeFrom("1825.00", "2026-06-15");
		Charge fee = Charge.charge(Percentage.of(money("10"), money("1380.00")));

		refused("The latest charge was made for another yearly price or another policy term.",
				() -> DateCorrection.of(latest, money("1200.00"), YEAR_2026, day("2026-06-08")));
		refused("The latest charge was made for another yearly price or another policy term.",
				() -> DateCorrection.of(latest, money("1825.00"), LEAP_TERM, day("2027-07-01")));
		refused("Only a charge for a number of days can be corrected.",
				() -> DateCorrection.of(latest.reversed(), money("1825.00"), YEAR_2026, day("2026-06-08")));
		refused("Only a charge for a number of days can be corrected.",
				() -> DateCorrection.of(fee, money("1825.00"), YEAR_2026, day("2026-06-08")));
		refused("The latest charge is missing.",
				() -> DateCorrection.of(null, money("1825.00"), YEAR_2026, day("2026-06-08")));
	}

	@Test
	void theDifferenceIsAlwaysTheReversalPlusTheRebill() {
		Charge old = chargeFrom("1825.00", "2026-06-15");
		Charge rebill = chargeFrom("1825.00", "2026-06-08");

		refused("The difference is not the reversal plus the rebill.",
				() -> new DateCorrection(old.reversed(), rebill, money("36.00")));
	}

}
