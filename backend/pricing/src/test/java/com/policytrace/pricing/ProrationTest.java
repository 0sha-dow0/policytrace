package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.LEAP_TERM;
import static com.policytrace.pricing.TestValues.YEAR_2026;
import static com.policytrace.pricing.TestValues.day;
import static com.policytrace.pricing.TestValues.money;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** SPEC 4.1: yearly price x days / days in term, rounded once. */
class ProrationTest {

	@ParameterizedTest(name = "{0} from {2}: {3} of {4} days is {5}")
	@CsvSource(textBlock = """
			# SPEC 15
			1825.00, 2026-01-01, 2026-06-15, 200, 365, 1000.00
			1825.00, 2026-01-01, 2026-06-08, 207, 365, 1035.00
			1825.00, 2026-01-01, 2026-06-20, 195, 365, 975.00
			1825.00, 2026-01-01, 2026-06-10, 205, 365, 1025.00
			1825.00, 2026-01-01, 2026-01-01, 365, 365, 1825.00
			1825.00, 2026-01-01, 2026-12-31, 1, 365, 5.00
			1200.00, 2026-01-01, 2026-06-15, 200, 365, 657.53
			1200.00, 2026-01-01, 2026-06-08, 207, 365, 680.55
			1200.00, 2026-01-01, 2026-06-20, 195, 365, 641.10
			1200.00, 2026-01-01, 2026-12-31, 1, 365, 3.29
			1200.00, 2027-06-01, 2027-12-01, 183, 366, 600.00
			# SPEC 4.6, the parts of the cancellation
			3650.00, 2026-01-01, 2026-10-01, 92, 365, 920.00
			1825.00, 2026-01-01, 2026-10-01, 92, 365, 460.00
			# A full year is the full price, whether it has 365 or 366 days
			3650.00, 2026-01-01, 2026-01-01, 365, 365, 3650.00
			1825.00, 2027-06-01, 2027-06-01, 366, 366, 1825.00
			# Around Feb 29 inside the term
			1825.00, 2027-06-01, 2028-02-28, 94, 366, 468.72
			1825.00, 2027-06-01, 2028-02-29, 93, 366, 463.73
			1825.00, 2027-06-01, 2028-03-01, 92, 366, 458.74
			1825.00, 2027-06-01, 2028-05-31, 1, 366, 4.99
			# A term that starts on Feb 29
			1825.00, 2028-02-29, 2028-02-29, 366, 366, 1825.00
			1825.00, 2028-02-29, 2028-03-01, 365, 366, 1820.01
			1200.00, 2028-02-29, 2028-03-01, 365, 366, 1196.72
			1200.00, 2028-02-29, 2029-02-28, 1, 366, 3.28
			# Exactly half a cent goes up: 600.005 and 0.005
			1200.01, 2027-06-01, 2027-12-01, 183, 366, 600.01
			1.83, 2027-06-01, 2028-05-31, 1, 366, 0.01
			""")
	void chargesOnlyTheCoveredDays(BigDecimal yearlyPrice, LocalDate termStart, LocalDate from, int days,
			int termDays, BigDecimal expected) {
		Proration proration = Proration.of(yearlyPrice, Term.oneYearFrom(termStart), from);

		assertEquals(expected, proration.result());
		assertEquals(days, proration.days());
		assertEquals(termDays, proration.termDays());
	}

	@Test
	void showsTheValueBeforeRoundingWithTenDecimals() {
		assertEquals(money("1000.0000000000"),
				Proration.of(money("1825.00"), YEAR_2026, day("2026-06-15")).unrounded());
		assertEquals(money("657.5342465753"), Proration.of(money("1200.00"), YEAR_2026, day("2026-06-15")).unrounded());
		assertEquals(money("600.0050000000"), Proration.of(money("1200.01"), LEAP_TERM, day("2027-12-01")).unrounded());
	}

	@Test
	void explainsItself() {
		assertEquals("$1,825.00 x 200 / 365 days = $1,000.00",
				Proration.of(money("1825"), YEAR_2026, day("2026-06-15")).formula());
		assertEquals("$1,234,567.80 x 1 / 366 days = $3,373.14",
				Proration.of(money("1234567.8"), LEAP_TERM, day("2028-05-31")).formula());
	}

	@Test
	void explainsItselfTheSameWayInEveryLanguage() {
		Locale before = Locale.getDefault();
		try {
			for (String language : new String[] { "de-DE", "ar-EG", "hi-IN-u-nu-deva" }) {
				Locale.setDefault(Locale.forLanguageTag(language));
				assertEquals("$1,825.00 x 200 / 365 days = $1,000.00",
						Proration.of(money("1825.00"), YEAR_2026, day("2026-06-15")).formula());
			}
		}
		finally {
			Locale.setDefault(before);
		}
	}

	@Test
	void canBeRebuiltFromItsSavedFields() {
		Proration saved = new Proration(money("1825.00"), 200, 365, day("2026-06-15"), day("2027-01-01"),
				money("1000.0000000000"), money("1000.00"));

		assertEquals(Proration.of(money("1825"), YEAR_2026, day("2026-06-15")), saved);
	}

	@Test
	void refusesNumbersThatDoNotAddUp() {
		refused("The result does not match the calculation.", () -> new Proration(money("1825.00"), 200, 365,
				day("2026-06-15"), day("2027-01-01"), money("1000.0000000000"), money("999.99")));
		refused("The result does not match the calculation.", () -> new Proration(money("1825.00"), 200, 365,
				day("2026-06-15"), day("2027-01-01"), money("999.9900000000"), money("1000.00")));
		refused("The number of days does not match the dates.", () -> new Proration(money("1825.00"), 201, 365,
				day("2026-06-15"), day("2027-01-01"), money("1005.0000000000"), money("1005.00")));
		refused("The number of days does not match the dates.", () -> new Proration(money("1825.00"), 200, 100,
				day("2026-06-15"), day("2027-01-01"), money("3650.0000000000"), money("3650.00")));
		refused("The number of days does not match the dates.", () -> new Proration(money("1825.00"), 0, 365,
				day("2027-01-01"), day("2027-01-01"), money("0.0000000000"), money("0.00")));
	}

	@Test
	void refusesBadInput() {
		refused("The yearly price cannot be negative.",
				() -> Proration.of(money("-1825.00"), YEAR_2026, day("2026-06-15")));
		refused("The yearly price can have at most 2 decimals.",
				() -> Proration.of(money("1825.001"), YEAR_2026, day("2026-06-15")));
		refused("The yearly price is missing.", () -> Proration.of(null, YEAR_2026, day("2026-06-15")));
		refused("The policy term is missing.", () -> Proration.of(money("1825.00"), null, day("2026-06-15")));
		refused("The date is missing.", () -> Proration.of(money("1825.00"), YEAR_2026, null));
		refused("2027-01-01 is outside the policy term. The covered days are 2026-01-01 to 2026-12-31.",
				() -> Proration.of(money("1825.00"), YEAR_2026, day("2027-01-01")));
	}

}
