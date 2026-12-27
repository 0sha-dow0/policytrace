package com.policytrace.ledger;

import static com.policytrace.ledger.LedgerTest.TODAY;
import static com.policytrace.ledger.LedgerTest.YEAR_2026;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.IntegrationTest;
import com.policytrace.policy.Statements;
import com.policytrace.policy.Statements.Line;
import com.policytrace.policy.Statements.Statement;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.Cancellation;
import com.policytrace.pricing.Cancellation.CoverageCredit;
import com.policytrace.pricing.Cancellation.Covered;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.DateCorrection;
import com.policytrace.pricing.PriceCorrection;
import com.policytrace.pricing.Proration;

/**
 * Random policies through the real ledger and the real database. The pricing tests prove the math. This one proves
 * that the ledger finds the right charge to correct and the right state of every line.
 */
@IntegrationTest
class LedgerRandomTest {

	/** Policy 1 uses this seed, policy 2 the next one, and so on. To replay one policy, put its seed here. */
	private static final long FIRST_SEED = 20_260_615;

	private static final int POLICIES = 200;

	@Autowired
	Ledger ledger;

	@Autowired
	Statements statements;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	JdbcClient jdbc;

	@Test
	void theLedgerAddsUpAfterEveryStep() {
		int correctionsOfACorrection = 0;
		for (long seed = FIRST_SEED; seed < FIRST_SEED + POLICIES; seed++) {
			History history = new History(seed);
			try {
				history.live();
			}
			catch (AssertionError | RuntimeException problem) {
				throw new AssertionError("Seed " + seed + ": " + problem.getMessage() + "\n\nThe ledger:\n"
						+ history.story(), problem);
			}
			correctionsOfACorrection += history.correctionsOfACorrection;
		}
		assertThat(correctionsOfACorrection).as("without these the test proves little").isGreaterThan(100);
	}

	/** What the test itself remembers about a coverage, to compare the ledger with. */
	private static class Cover {

		final long id;

		BigDecimal yearlyPrice;

		long version;

		LocalDate from;

		Cover(long id, BigDecimal yearlyPrice) {
			this.id = id;
			this.yearlyPrice = yearlyPrice;
		}

	}

	private class History {

		final Random random;

		final TestPolicy policy = new TestPolicy(jdbc);

		final List<Cover> covers = new ArrayList<>();

		/** The credits and the fee together, once the policy is cancelled. */
		BigDecimal cancellationTotal = BigDecimal.ZERO;

		/** Successful payments minus successful refunds. */
		BigDecimal moneyReceived = BigDecimal.ZERO;

		/** Above zero for a payment, below zero for a refund. */
		BigDecimal moneyUnderWay = BigDecimal.ZERO;

		int correctionsOfACorrection;

		History(long seed) {
			random = new Random(seed);
		}

		void live() {
			add("GENERAL_LIABILITY", new BigDecimal("3650.00"), YEAR_2026.start(), EntryType.PREMIUM);
			for (int steps = 5 + random.nextInt(10); steps > 0; steps--) {
				switch (random.nextInt(5)) {
					case 0 -> addNext();
					case 1 -> settle();
					case 2 -> correctPrice();
					default -> correct();
				}
			}
			if (random.nextBoolean()) {
				cancel();
				settle();
				settle();
			}
		}

		void addNext() {
			if (covers.size() <= AddOn.values().length) {
				AddOn next = AddOn.values()[covers.size() - 1];
				add(next.name(), next.yearlyPrice(), randomDay(), EntryType.ENDORSEMENT);
			}
		}

		void add(String code, BigDecimal yearlyPrice, LocalDate from, EntryType type) {
			Cover cover = new Cover(policy.coverage(code, yearlyPrice), yearlyPrice);
			cover.from = from;
			cover.version = policy.version(cover.id, from);
			Charge charge = Charge.charge(Proration.of(yearlyPrice, YEAR_2026, from));
			transaction.executeWithoutResult(status -> ledger.post(policy.id, cover.version,
					policy.event("COVERAGE_ADDED"), type, charge, TODAY));
			covers.add(cover);
			check();
		}

		void correct() {
			LocalDate newDate = randomDay();
			if (covers.size() == 1) {
				return;
			}
			Cover cover = covers.get(1 + random.nextInt(covers.size() - 1));
			if (newDate.equals(cover.from)) {
				return;
			}
			transaction.executeWithoutResult(status -> {
				LedgerEntry latest = ledger.latestCharge(cover.id).orElseThrow();
				if (latest.type() == EntryType.REBILL) {
					correctionsOfACorrection++;
				}
				DateCorrection correction = DateCorrection.of(latest.charge(), cover.yearlyPrice, YEAR_2026, newDate);
				cover.version = policy.version(cover.id, newDate);
				ledger.correctDate(policy.id, cover.version, policy.event("DATE_CORRECTED"), correction, TODAY);
			});
			cover.from = newDate;
			check();
		}

		/** The sales, the business type or the limit were wrong, so the main cover costs something else. */
		void correctPrice() {
			Cover main = covers.getFirst();
			BigDecimal newPrice = BigDecimal.valueOf(50 + random.nextInt(2_000_000), 2);
			transaction.executeWithoutResult(status -> {
				jdbc.sql("update coverages set annual_price = ? where id = ?").params(newPrice, main.id).update();
				main.version = policy.version(main.id, main.from);
				ledger.correctPrice(policy.id, main.version, policy.event("PRICE_CORRECTED"),
						PriceCorrection.of(ledger.latestCharge(main.id).orElseThrow().charge(), newPrice, YEAR_2026),
						TODAY);
			});
			main.yearlyPrice = newPrice;
			check();
		}

		/** Pays what is due or refunds the credit. One in three fails. */
		void settle() {
			BigDecimal open = ledger.summary(policy.id).open();
			if (open.signum() == 0) {
				return;
			}
			boolean payment = open.signum() > 0;
			String amount = open.abs().toPlainString();
			LedgerEntry[] lines = ledger.openLines(policy.id).toArray(LedgerEntry[]::new);
			long id = payment ? policy.payment("PENDING", amount, lines) : policy.refund("PROCESSING", amount, lines);
			moneyUnderWay = open;
			check();

			boolean succeeds = random.nextInt(3) > 0;
			policy.finish(payment ? "payments" : "refunds", id, succeeds ? "SUCCEEDED" : "FAILED");
			moneyUnderWay = BigDecimal.ZERO;
			if (succeeds) {
				moneyReceived = moneyReceived.add(open);
			}
			check();
		}

		void cancel() {
			CancelledBy who = random.nextBoolean() ? CancelledBy.INSURER : CancelledBy.CUSTOMER;
			Cancellation cancellation = Cancellation.of(YEAR_2026, randomDay(), who,
					covers.stream().map(cover -> new Covered(cover.id, cover.yearlyPrice, cover.from)).toList());
			transaction.executeWithoutResult(status -> {
				long event = policy.event("CANCELLED");
				for (CoverageCredit credit : cancellation.credits()) {
					long version = covers.stream()
						.filter(cover -> cover.id == credit.coverageId())
						.findFirst()
						.orElseThrow().version;
					ledger.post(policy.id, version, event, EntryType.CANCELLATION_CREDIT, credit.charge(), TODAY);
				}
				cancellation.fee().ifPresent(
						fee -> ledger.post(policy.id, null, event, EntryType.EARLY_CANCELLATION_FEE, fee, TODAY));
			});
			cancellationTotal = cancellation.total();
			check();
		}

		void check() {
			BigDecimal expected = cancellationTotal;
			for (Cover cover : covers) {
				Proration valid = (Proration) ledger.latestCharge(cover.id).orElseThrow().calculation();
				assertThat(valid.from()).as("date of the valid charge").isEqualTo(cover.from);
				expected = expected.add(price(cover));
			}
			BigDecimal total = ledger.entries(policy.id)
				.stream()
				.map(LedgerEntry::amount)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
			assertThat(total).as("all entries together").isEqualByComparingTo(expected);

			AccountSummary summary = ledger.summary(policy.id);
			assertThat(summary.balance()).as("balance").isEqualByComparingTo(expected.subtract(moneyReceived));
			assertThat(summary.inProgress()).as("in progress").isEqualByComparingTo(moneyUnderWay);
			assertThat(summary.open()).as("open")
				.isEqualByComparingTo(expected.subtract(moneyReceived).subtract(moneyUnderWay));
			checkStatement(summary.balance());
		}

		/** The statement adds up line by line, and ends at the balance of the account. */
		void checkStatement(BigDecimal balance) {
			Statement statement = statements.of(policy.id);
			BigDecimal sum = BigDecimal.ZERO;
			for (Line line : statement.lines()) {
				sum = sum.add(line.amount());
				assertThat(line.balance()).as("balance after each line").isEqualByComparingTo(sum);
			}
			assertThat(sum).as("last line").isEqualByComparingTo(balance);
			assertThat(statement.balance()).as("balance of the statement").isEqualTo(balance);
		}

		/** A second opinion on the price for the current date, in whole cents and without the pricing module. */
		BigDecimal price(Cover cover) {
			long days = YEAR_2026.end().toEpochDay() - cover.from.toEpochDay();
			long yearlyCents = cover.yearlyPrice.movePointRight(2).longValueExact();
			return BigDecimal.valueOf((2 * yearlyCents * days + 365) / (2 * 365), 2);
		}

		LocalDate randomDay() {
			return YEAR_2026.start().plusDays(random.nextInt(365));
		}

		String story() {
			return ledger.entries(policy.id)
				.stream()
				.map(entry -> entry.type() + " " + entry.amount() + "   (" + entry.calculation().formula() + ")")
				.collect(Collectors.joining("\n"));
		}

	}

}
