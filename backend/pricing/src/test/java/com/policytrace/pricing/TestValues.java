package com.policytrace.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.function.Executable;

/** Short names for the values that most examples use. */
final class TestValues {

	/** The term of the SPEC examples: Jan 1, 2026 to Jan 1, 2027, 365 days. */
	static final Term YEAR_2026 = new Term(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1));

	/** Jun 1, 2027 to Jun 1, 2028, 366 days, because Feb 29, 2028 is inside. */
	static final Term LEAP_TERM = new Term(LocalDate.of(2027, 6, 1), LocalDate.of(2028, 6, 1));

	private TestValues() {
	}

	static BigDecimal money(String amount) {
		return new BigDecimal(amount);
	}

	static LocalDate day(String date) {
		return LocalDate.parse(date);
	}

	static Charge chargeFrom(String yearlyPrice, String date) {
		return Charge.charge(Proration.of(money(yearlyPrice), YEAR_2026, day(date)));
	}

	static void refused(String sentence, Executable action) {
		assertEquals(sentence, assertThrowsExactly(IllegalArgumentException.class, action).getMessage());
	}

}
