package com.policytrace.pricing;

import static com.policytrace.pricing.TestValues.YEAR_2026;
import static com.policytrace.pricing.TestValues.day;
import static com.policytrace.pricing.TestValues.refused;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** SPEC 4.1: every policy runs one year and the end date is not covered. */
class TermTest {

	@ParameterizedTest(name = "{0} to {1} is {2} days")
	@CsvSource(textBlock = """
			2026-01-01, 2027-01-01, 365
			2027-06-01, 2028-06-01, 366
			# Feb 28 is the end date, so Feb 29 is not in this term
			2027-02-28, 2028-02-28, 365
			2027-03-01, 2028-03-01, 366
			2028-02-28, 2029-02-28, 366
			# There is no Feb 29, 2029, so the term ends on Mar 1, and Feb 28 is its last covered day
			2028-02-29, 2029-03-01, 366
			""")
	void oneYear(LocalDate start, LocalDate end, int days) {
		Term term = Term.oneYearFrom(start);

		assertEquals(new Term(start, end), term);
		assertEquals(days, term.days());
		assertEquals(days, term.daysFrom(start));
		assertEquals(1, term.daysFrom(end.minusDays(1)));
	}

	@Test
	void theEndDateIsNotCovered() {
		assertFalse(YEAR_2026.covers(day("2025-12-31")));
		assertTrue(YEAR_2026.covers(day("2026-01-01")));
		assertTrue(YEAR_2026.covers(day("2026-12-31")));
		assertFalse(YEAR_2026.covers(day("2027-01-01")));
	}

	@Test
	void refusesDaysOutsideTheTerm() {
		refused("2025-12-31 is outside the policy term. The covered days are 2026-01-01 to 2026-12-31.",
				() -> YEAR_2026.daysFrom(day("2025-12-31")));
		refused("2027-01-01 is outside the policy term. The covered days are 2026-01-01 to 2026-12-31.",
				() -> YEAR_2026.daysFrom(day("2027-01-01")));
	}

	@Test
	void refusesAWrongOrMissingDate() {
		refused("A policy runs one year. From 2026-01-01 it must end on 2027-01-01, not on 2026-12-31.",
				() -> new Term(day("2026-01-01"), day("2026-12-31")));
		refused("A policy runs one year. From 2026-01-01 it must end on 2027-01-01, not on 2025-01-01.",
				() -> new Term(day("2026-01-01"), day("2025-01-01")));
		refused("A policy runs one year. From 2028-02-29 it must end on 2029-03-01, not on 2029-02-28.",
				() -> new Term(day("2028-02-29"), day("2029-02-28")));
		refused("The start date is missing.", () -> new Term(null, day("2027-01-01")));
		refused("The end date is missing.", () -> new Term(day("2026-01-01"), null));
		refused("The start date is missing.", () -> Term.oneYearFrom(null));
		refused("The date is missing.", () -> YEAR_2026.covers(null));
	}

}
