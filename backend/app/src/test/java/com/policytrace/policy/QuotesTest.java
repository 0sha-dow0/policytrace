package com.policytrace.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.policytrace.customer.Customer;
import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.BusinessType;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.pricing.Term;
import com.policytrace.web.ApiException;

/** Prices and allowed dates, without a database. */
class QuotesTest {

	@Test
	void theReferenceCaseWithBothAddOns() {
		Quote quote = Quote.of(customer("500000.00"), CoverageLimit.ONE_MILLION, LocalDate.of(2026, 1, 1),
				List.of(AddOn.HIRED_AUTO, AddOn.LIQUOR_LIABILITY));

		assertThat(quote.coverages()).extracting(coverage -> coverage.charge().calculation().formula())
			.containsExactly("$3,650.00 x 365 / 365 days = $3,650.00", "$1,825.00 x 365 / 365 days = $1,825.00",
					"$1,200.00 x 365 / 365 days = $1,200.00");
		assertThat(quote.total()).isEqualTo("6675.00");
	}

	/** 366 days in the term, and still exactly one yearly price. */
	@Test
	void aPolicyThatStartsOnFeb29() {
		Quote quote = Quote.of(customer("500000.00"), CoverageLimit.TWO_MILLION, LocalDate.of(2028, 2, 29), List.of());

		assertThat(quote.term()).isEqualTo(new Term(LocalDate.of(2028, 2, 29), LocalDate.of(2029, 3, 1)));
		assertThat(quote.term().days()).isEqualTo(366);
		assertThat(quote.total()).isEqualTo("4380.00");
	}

	/** Three days in each row: the first allowed one, the last allowed one, and today. */
	@ParameterizedTest
	@CsvSource({ "2026-12-26, 2025-12-27, 2027-03-26", "2027-01-01, 2026-01-02, 2027-04-01",
			// Around Feb 29
			"2028-02-29, 2027-03-01, 2028-05-29", "2029-02-28, 2028-02-29, 2029-05-29",
			"2029-03-01, 2028-03-02, 2029-05-30" })
	void startDatesFromAlmostAYearBackTo90DaysAhead(LocalDate today, LocalDate earliest, LocalDate latest) {
		assertThatCode(() -> Quotes.checkStartDate(earliest, today)).doesNotThrowAnyException();
		assertThatCode(() -> Quotes.checkStartDate(latest, today)).doesNotThrowAnyException();
		assertRefused(earliest.minusDays(1), today, "The earliest is " + earliest);
		assertRefused(latest.plusDays(1), today, "The latest is " + latest);
	}

	/** The rule is one line of date math. This checks that it means "has not ended yet", for every day of 8 years. */
	@Test
	void theEarliestDateIsAlwaysTheFirstPolicyThatHasNotEnded() {
		for (LocalDate today = LocalDate.of(2024, 1, 1); today.getYear() < 2032; today = today.plusDays(1)) {
			for (LocalDate start = today.minusDays(368); start.isBefore(today.minusDays(363)); start = start
				.plusDays(1)) {
				boolean ended = !Term.oneYearFrom(start).end().isAfter(today);
				assertThat(isAllowed(start, today)).as("start %s, today %s", start, today).isEqualTo(!ended);
			}
		}
	}

	@ParameterizedTest
	@CsvSource({ "-999999999-01-01", "+999999999-12-31" })
	void absurdDatesAreRefusedToo(LocalDate startDate) {
		assertThat(isAllowed(startDate, LocalDate.of(2026, 12, 26))).isFalse();
	}

	private static boolean isAllowed(LocalDate startDate, LocalDate today) {
		try {
			Quotes.checkStartDate(startDate, today);
			return true;
		}
		catch (ApiException e) {
			return false;
		}
	}

	private static void assertRefused(LocalDate startDate, LocalDate today, String message) {
		assertThatThrownBy(() -> Quotes.checkStartDate(startDate, today))
			.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.fields()).containsOnlyKeys("startDate")
				.extractingByKey("startDate")
				.asString()
				.contains(message));
	}

	private static Customer customer(String sales) {
		return new Customer("Rosewood Bakery", BusinessType.BAKERY, new BigDecimal(sales), "a@b.example");
	}

}
