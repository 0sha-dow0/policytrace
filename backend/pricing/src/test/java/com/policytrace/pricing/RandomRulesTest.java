package com.policytrace.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import com.policytrace.pricing.AccountSummary.LineState;
import com.policytrace.pricing.PolicyHistory.Coverage;
import com.policytrace.pricing.PolicyHistory.Entry;

/**
 * SPEC 15: rules that must hold for every history, tried on random ones. The expected amounts are worked out here a
 * second time in whole cents, without the pricing classes, so a mistake there cannot hide itself.
 */
class RandomRulesTest {

	/** Case 1 uses this seed, case 2 the next one, and so on. To replay one case, put its seed here. */
	private static final long FIRST_SEED = 20_260_615;

	private static final int CASES = 2_000;

	private static final int MOST_STEPS = 60;

	/** Rule 1. */
	@Test
	void changingADateAndChangingItBackLeavesTheTotalUnchanged() {
		forEachCase(history -> {
			history.issueWithAnAddedCoverage();
			for (int round = history.numberFrom1To(5); round > 0; round--) {
				Coverage coverage = history.anyAddedCoverage();
				LocalDate before = coverage.effectiveDate;
				long total = total(history.entries);

				history.correct(coverage, history.anotherDay(coverage));
				history.randomMoneyStep();
				history.correct(coverage, before);

				assertEquals(total, total(history.entries), "total in cents after changing the date back");
				history.randomMoneyStep();
			}
		});
	}

	/** Rule 2. */
	@Test
	void afterAnyChainOfCorrectionsTheTotalIsThePriceForTheFinalDate() {
		forEachCase(history -> {
			history.issueWithAnAddedCoverage();
			checkEveryCoverageCostsItsPrice(history);
			for (int corrections = history.numberFrom1To(10); corrections > 0; corrections--) {
				Coverage coverage = history.anyAddedCoverage();
				history.correct(coverage, history.anotherDay(coverage));
				checkEveryCoverageCostsItsPrice(history);
				history.randomMoneyStep();
			}
		});
	}

	/** Rule 3. */
	@Test
	void refundsNeverExceedWhatWasPaid() {
		forEachCase(history -> live(history, () -> {
			long refunds = cents(history.refunded) + (history.refund == null ? 0 : cents(history.refund.amount()));
			assertTrue(refunds <= cents(history.paid),
					"refunds of " + refunds + " cents exceed the " + cents(history.paid) + " cents paid");
		}));
	}

	/** Rule 4. */
	@Test
	void theBalanceIsAlwaysTheOpenLinesPlusTheLinesInProgress() {
		forEachCase(history -> live(history, () -> {
			AccountSummary summary = history.summary();
			assertEquals(summary.balance(), summary.open().add(summary.inProgress()), "open plus in progress");

			long open = total(history.entries.stream().filter(entry -> entry.state == LineState.OPEN).toList());
			long inProgress = (history.payment == null ? 0 : cents(history.payment.amount()))
					- (history.refund == null ? 0 : cents(history.refund.amount()));
			assertEquals(total(history.entries) - cents(history.paid) + cents(history.refunded),
					cents(summary.balance()), "balance in cents");
			assertEquals(open, cents(summary.open()), "open lines in cents");
			assertEquals(inProgress, cents(summary.inProgress()), "payment minus refund under way, in cents");
		}));
	}

	/** Not one of the four rules, but the one a customer would check: what is left after the last refund. */
	@Test
	void afterACancellationTheCustomerHasPaidForTheUsedDaysAndTheFee() {
		forEachCase(history -> {
			history.issueWithAnAddedCoverage();
			for (int step = history.numberFrom1To(15); step > 0 && history.isActive(); step--) {
				history.randomStep();
			}
			if (history.isActive()) {
				history.cancel();
			}
			while (!history.isOver()) {
				history.randomMoneyStep();
			}

			long usedDays = 0;
			long unusedDays = 0;
			for (Coverage coverage : history.coverages) {
				LocalDate from = coverage.effectiveDate;
				boolean started = history.cancelledOn.isAfter(from);
				long unused = priceInCents(coverage, started ? history.cancelledOn : from, history.term.start());
				usedDays += priceInCents(coverage, from, history.term.start()) - unused;
				unusedDays += unused;
			}
			boolean withFee = history.cancelledBy == CancelledBy.CUSTOMER
					&& !history.cancelledOn.equals(history.term.start());
			long fee = withFee ? (unusedDays + 5) / 10 : 0;
			assertEquals(usedDays + fee, cents(history.paid) - cents(history.refunded), "cents kept in the end");
		});
	}

	/** Guards the rules above. They prove nothing if no history ever fails a payment or cancels. */
	@Test
	void theHistoriesContainEveryKindOfStep() {
		Set<String> steps = Set.of("Payment started", "Payment succeeded", "Payment failed", "Payment page closed",
				"already paid", "Refund started", "Card chosen", "Refund succeeded", "Refund failed",
				"Refund request closed", "added from", "corrected from", "by INSURER", "by CUSTOMER",
				"EARLY_CANCELLATION_FEE", "Withdrawn", "/ 366 days", "issued for 2028-02-29");
		Map<String, Integer> histories = new TreeMap<>();
		forEachCase(history -> {
			live(history, () -> {
			});
			steps.stream().filter(history.story()::contains).forEach(step -> histories.merge(step, 1, Integer::sum));
		});
		for (String step : steps) {
			int found = histories.getOrDefault(step, 0);
			assertTrue(found >= 50, "\"" + step + "\" happens in only " + found + " histories");
		}
	}

	private static void checkEveryCoverageCostsItsPrice(PolicyHistory history) {
		for (Coverage coverage : history.coverages) {
			List<Entry> own = history.entries.stream().filter(entry -> entry.coverage == coverage).toList();
			assertEquals(priceInCents(coverage, coverage.effectiveDate, history.term.start()), total(own),
					"cents charged for coverage " + coverage.id);
		}
	}

	/**
	 * The second opinion: yearly price x days / days in term in whole cents, half a cent goes up. A term has 366 days
	 * when Feb 29 is one of them, otherwise 365.
	 */
	private static long priceInCents(Coverage coverage, LocalDate from, LocalDate termStart) {
		boolean leap = termStart.datesUntil(termStart.plusDays(366))
			.anyMatch(day -> day.getMonthValue() == 2 && day.getDayOfMonth() == 29);
		long termDays = leap ? 366 : 365;
		long days = termDays - (from.toEpochDay() - termStart.toEpochDay());
		return (2 * cents(coverage.yearlyPrice) * days + termDays) / (2 * termDays);
	}

	private static long total(List<Entry> entries) {
		return entries.stream().mapToLong(entry -> cents(entry.charge.amount())).sum();
	}

	private static long cents(BigDecimal amount) {
		return amount.movePointRight(2).longValueExact();
	}

	/** From issue until everything is settled after the end, or until the most steps. Checks after every step. */
	private static void live(PolicyHistory history, Runnable check) {
		history.issue();
		check.run();
		for (int step = 1; step < MOST_STEPS && !history.isOver(); step++) {
			history.randomStep();
			check.run();
		}
	}

	private static void forEachCase(Consumer<PolicyHistory> test) {
		LongStream.range(FIRST_SEED, FIRST_SEED + CASES).forEach(seed -> {
			PolicyHistory history = new PolicyHistory(seed);
			try {
				test.accept(history);
			}
			catch (AssertionError | RuntimeException problem) {
				throw new AssertionError(
						"Seed " + seed + ": " + problem.getMessage() + "\n\nThe case:\n" + history.story(), problem);
			}
		});
	}

}
