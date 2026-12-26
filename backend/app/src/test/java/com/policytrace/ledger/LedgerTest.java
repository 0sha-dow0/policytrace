package com.policytrace.ledger;

import static com.policytrace.ledger.EntryType.CANCELLATION_CREDIT;
import static com.policytrace.ledger.EntryType.EARLY_CANCELLATION_FEE;
import static com.policytrace.ledger.EntryType.ENDORSEMENT;
import static com.policytrace.ledger.EntryType.PREMIUM;
import static com.policytrace.ledger.EntryType.REBILL;
import static com.policytrace.ledger.EntryType.REVERSAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.IntegrationTest;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.pricing.AccountSummary.LineState;
import com.policytrace.pricing.Calculation;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.DateCorrection;
import com.policytrace.pricing.Percentage;
import com.policytrace.pricing.Proration;
import com.policytrace.pricing.Term;

@IntegrationTest
class LedgerTest {

	static final LocalDate JUN_8 = LocalDate.of(2026, 6, 8);

	static final LocalDate JUN_15 = LocalDate.of(2026, 6, 15);

	static final LocalDate JUN_20 = LocalDate.of(2026, 6, 20);

	static final LocalDate TODAY = LocalDate.of(2026, 7, 6);

	static final Term YEAR_2026 = Term.oneYearFrom(LocalDate.of(2026, 1, 1));

	/** The $1,825.00 add-on, with the amounts of SPEC 15 written out. */
	static final Calculation FROM_JUN_8 = proration(207, JUN_8, "1035.0000000000", "1035.00");

	static final Calculation FROM_JUN_15 = proration(200, JUN_15, "1000.0000000000", "1000.00");

	static final Calculation FROM_JUN_20 = proration(195, JUN_20, "975.0000000000", "975.00");

	@Autowired
	Ledger ledger;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	JdbcClient jdbc;

	TestPolicy policy;

	long addOn;

	@BeforeEach
	void aPolicyWithAnAddOn() {
		policy = new TestPolicy(jdbc);
		addOn = policy.addOn();
	}

	@Test
	void aChargeIsSavedWithEverythingBehindIt() {
		long version = policy.version(addOn, JUN_15);
		long event = policy.event("COVERAGE_ADDED");
		Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);

		LedgerEntry entry = inTransaction(
				() -> ledger.post(policy.id, version, event, ENDORSEMENT, Charge.charge(FROM_JUN_15), TODAY));

		assertThat(entry.policyId()).isEqualTo(policy.id);
		assertThat(entry.coverageVersionId()).isEqualTo(version);
		assertThat(entry.eventId()).isEqualTo(event);
		assertThat(entry.type()).isEqualTo(ENDORSEMENT);
		assertThat(entry.amount()).isEqualTo("1000.00");
		assertThat(entry.reversesId()).isNull();
		assertThat(entry.calculation()).isEqualTo(FROM_JUN_15);
		assertThat(entry.recordedOn()).as("the date given by the caller").isEqualTo(TODAY);
		assertThat(entry.recordedAt()).as("the real time").isBetween(before, Instant.now().plusMillis(1));
		assertThat(ledger.entries(policy.id)).containsExactly(entry);
	}

	@Test
	void theCalculationIsSavedAsInTheContract() {
		LedgerEntry entry = addedFromJun15();

		assertThat(jdbc.sql("select calculation = cast(? as jsonb) from ledger_entries where id = ?")
			.params(CalculationJsonTest.PRORATION_JSON, entry.id())
			.query(Boolean.class)
			.single()).isTrue();
	}

	@Test
	void aCancellationPostsCreditsAndOneFeeForTheWholePolicy() {
		long version = policy.version(addOn, JUN_15);
		long event = policy.event("CANCELLED");
		Calculation unused = proration(92, LocalDate.of(2026, 10, 1), "460.0000000000", "460.00");

		inTransaction(() -> {
			ledger.post(policy.id, version, event, CANCELLATION_CREDIT, Charge.credit(unused), TODAY);
			return ledger.post(policy.id, null, event, EARLY_CANCELLATION_FEE, Charge.charge(fee()), TODAY);
		});

		assertThat(ledger.entries(policy.id))
			.extracting(LedgerEntry::type, LedgerEntry::amount, LedgerEntry::coverageVersionId)
			.containsExactly(tuple(CANCELLATION_CREDIT, new BigDecimal("-460.00"), version),
					tuple(EARLY_CANCELLATION_FEE, new BigDecimal("46.00"), null));
		assertThat(ledger.latestCharge(addOn)).as("a credit is not a charge").isEmpty();
	}

	/** SPEC 4.4: paid from Jun 15, corrected to Jun 8, and then corrected once more. */
	@Test
	void aCorrectionReversesTheLatestChargeAndNeverTheFirst() {
		LedgerEntry first = addedFromJun15();
		policy.payment("SUCCEEDED", "1000.00", first);
		assertThat(ledger.openLines(policy.id)).isEmpty();

		long secondVersion = correct(correction(FROM_JUN_15, JUN_8), JUN_8);

		LedgerEntry second = ledger.latestCharge(addOn).orElseThrow();
		assertThat(ledger.openLines(policy.id))
			.extracting(LedgerEntry::type, LedgerEntry::amount, LedgerEntry::reversesId, LedgerEntry::coverageVersionId)
			.containsExactly(tuple(REVERSAL, new BigDecimal("-1000.00"), first.id(), secondVersion),
					tuple(REBILL, new BigDecimal("1035.00"), null, secondVersion));
		assertThat(openTotal()).isEqualTo("35.00");

		long thirdVersion = correct(correction(FROM_JUN_8, JUN_20), JUN_20);

		assertThat(ledger.entries(policy.id))
			.extracting(LedgerEntry::type, LedgerEntry::amount, LedgerEntry::reversesId, LedgerEntry::calculation)
			.containsExactly(tuple(ENDORSEMENT, new BigDecimal("1000.00"), null, FROM_JUN_15),
					tuple(REVERSAL, new BigDecimal("-1000.00"), first.id(), FROM_JUN_15),
					tuple(REBILL, new BigDecimal("1035.00"), null, FROM_JUN_8),
					tuple(REVERSAL, new BigDecimal("-1035.00"), second.id(), FROM_JUN_8),
					tuple(REBILL, new BigDecimal("975.00"), null, FROM_JUN_20));
		assertThat(openTotal()).as("$1,000.00 paid for $975.00").isEqualTo("-25.00");
		assertThat(ledger.latestCharge(addOn).orElseThrow().coverageVersionId()).isEqualTo(thirdVersion);
	}

	@Test
	void aCorrectionOfAnOlderChargeSavesNothing() {
		addedFromJun15();
		correct(correction(FROM_JUN_15, JUN_8), JUN_8);

		assertThatThrownBy(() -> correct(correction(FROM_JUN_15, JUN_20), JUN_20))
			.isInstanceOf(LedgerConflictException.class)
			.hasMessage("The latest charge is not the one this correction was calculated from.");

		assertThat(ledger.entries(policy.id)).hasSize(3);
	}

	/** The right amount is not enough: people would see the wrong explanation. */
	@Test
	void aCorrectionWithAnotherCalculationSavesNothing() {
		addedFromJun15();
		Calculation sameAmount = new Proration(new BigDecimal("3650.00"), 100, 365, LocalDate.of(2026, 9, 23),
				LocalDate.of(2027, 1, 1), new BigDecimal("1000.0000000000"), new BigDecimal("1000.00"));
		DateCorrection wrong = new DateCorrection(Charge.credit(sameAmount), Charge.charge(FROM_JUN_8),
				new BigDecimal("35.00"));

		assertThatThrownBy(() -> correct(wrong, JUN_8))
			.isInstanceOf(LedgerConflictException.class);

		assertThat(ledger.entries(policy.id)).hasSize(1);
	}

	@Test
	void aCoverageWithoutAChargeCannotBeCorrected() {
		addedFromJun15();
		long uncharged = policy.addOn();
		long version = policy.version(uncharged, JUN_8);
		long event = policy.event("DATE_CORRECTED");

		assertThatThrownBy(() -> inTransaction(() -> {
			ledger.correctDate(policy.id, version, event, correction(FROM_JUN_15, JUN_8), TODAY);
			return null;
		})).isInstanceOf(LedgerConflictException.class).hasMessage("This coverage has no charge to correct.");
	}

	@Test
	void aCoverageIsChargedOnlyOnceUntilThatChargeIsReversed() {
		LedgerEntry first = addedFromJun15();
		long version = policy.version(addOn, JUN_8);
		long event = policy.event("COVERAGE_ADDED");
		for (EntryType type : List.of(PREMIUM, ENDORSEMENT)) {
			assertThatThrownBy(() -> inTransaction(
					() -> ledger.post(policy.id, version, event, type, Charge.charge(FROM_JUN_8), TODAY)))
				.isInstanceOf(LedgerConflictException.class)
				.hasMessage("This coverage was already charged.");
		}
		assertThat(ledger.entries(policy.id)).containsExactly(first);

		reverse(policy, first);
		LedgerEntry again = inTransaction(
				() -> ledger.post(policy.id, version, event, ENDORSEMENT, Charge.charge(FROM_JUN_8), TODAY));

		assertThat(ledger.latestCharge(addOn)).contains(again);
	}

	@Test
	void aReversalCannotBeReversed() {
		addedFromJun15();
		correct(correction(FROM_JUN_15, JUN_8), JUN_8);
		LedgerEntry reversal = ledger.entries(policy.id).get(1);

		assertThatThrownBy(() -> reverse(policy, reversal)).isInstanceOf(IllegalArgumentException.class)
			.hasMessage("A reversal cannot be reversed.");
	}

	@Test
	void anEntryReversedByACorrectionCannotBeReversedAgain() {
		LedgerEntry first = addedFromJun15();
		correct(correction(FROM_JUN_15, JUN_8), JUN_8);

		assertThatThrownBy(() -> reverse(policy, first)).isInstanceOf(LedgerConflictException.class)
			.hasMessage("This entry was already reversed.");
	}

	@Test
	void nothingOfAnotherPolicyIsAccepted() {
		LedgerEntry entry = addedFromJun15();
		long version = policy.version(addOn, JUN_15);
		TestPolicy other = new TestPolicy(jdbc);
		long event = other.event("COVERAGE_ADDED");

		assertThatThrownBy(() -> reverse(other, entry)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("has no ledger entry");
		assertThatThrownBy(() -> inTransaction(
				() -> ledger.post(other.id, version, event, ENDORSEMENT, Charge.charge(FROM_JUN_15), TODAY)))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("has no coverage version");
		assertThatThrownBy(() -> inTransaction(
				() -> ledger.post(policy.id, version, event, ENDORSEMENT, Charge.charge(FROM_JUN_15), TODAY)))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("has no event");
		assertThat(ledger.entries(other.id)).isEmpty();
		assertThat(ledger.entries(policy.id)).containsExactly(entry);
	}

	@ParameterizedTest
	@CsvSource({ "REVERSAL", "REBILL" })
	void correctionEntriesCannotBePostedByHand(EntryType type) {
		long version = policy.version(addOn, JUN_15);
		long event = policy.event("COVERAGE_ADDED");

		assertThatThrownBy(() -> inTransaction(
				() -> ledger.post(policy.id, version, event, type, Charge.charge(FROM_JUN_15), TODAY)))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void writingWithoutATransactionIsRefused() {
		long version = policy.version(addOn, JUN_15);
		long event = policy.event("COVERAGE_ADDED");

		assertThatThrownBy(() -> ledger.post(policy.id, version, event, ENDORSEMENT, Charge.charge(FROM_JUN_15), TODAY))
			.isInstanceOf(IllegalTransactionStateException.class);
		assertThatThrownBy(() -> ledger.correctDate(policy.id, version, event,
				correction(FROM_JUN_15, JUN_8), TODAY))
			.isInstanceOf(IllegalTransactionStateException.class);
		assertThatThrownBy(() -> ledger.reverse(policy.id, 1, event, TODAY))
			.isInstanceOf(IllegalTransactionStateException.class);
		assertThat(ledger.entries(policy.id)).isEmpty();
	}

	@Test
	void entriesDisappearWhenTheRestOfTheActionFails() {
		assertThatThrownBy(() -> inTransaction(() -> {
			addedFromJun15();
			throw new IllegalStateException("something later failed");
		})).hasMessage("something later failed");

		assertThat(ledger.entries(policy.id)).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "PENDING, IN_PROGRESS", "SUCCEEDED, SETTLED", "FAILED, OPEN", "CLOSED, OPEN" })
	void aPaymentDecidesTheStateOfItsLines(String status, LineState expected) {
		LedgerEntry entry = addedFromJun15();
		policy.payment(status, "1000.00", entry);

		Ledger.Account account = ledger.account(policy.id);

		assertThat(account.lines()).containsExactly(new AccountSummary.Line(entry.amount(), expected));
		assertThat(account.paid()).isEqualTo(status.equals("SUCCEEDED") ? "1000.00" : "0.00");
		assertThat(account.refunded()).isEqualTo("0.00");
		assertThat(ledger.openLines(policy.id)).hasSize(expected == LineState.OPEN ? 1 : 0);
	}

	@ParameterizedTest
	@CsvSource({ "WAITING_FOR_CARD, IN_PROGRESS", "PROCESSING, IN_PROGRESS", "SUCCEEDED, SETTLED", "FAILED, OPEN",
			"CLOSED, OPEN" })
	void aRefundDecidesTheStateOfItsLines(String status, LineState expected) {
		long version = policy.version(addOn, JUN_15);
		long event = policy.event("CANCELLED");
		LedgerEntry credit = inTransaction(
				() -> ledger.post(policy.id, version, event, CANCELLATION_CREDIT, Charge.credit(FROM_JUN_15), TODAY));
		policy.refund(status, "1000.00", credit);

		Ledger.Account account = ledger.account(policy.id);

		assertThat(account.lines()).containsExactly(new AccountSummary.Line(credit.amount(), expected));
		assertThat(account.refunded()).isEqualTo(status.equals("SUCCEEDED") ? "1000.00" : "0.00");
		assertThat(account.paid()).isEqualTo("0.00");
		assertThat(ledger.openLines(policy.id)).hasSize(expected == LineState.OPEN ? 1 : 0);
	}

	@Test
	void aLineIsSettledByTheTryThatSucceeded() {
		LedgerEntry entry = addedFromJun15();
		policy.payment("FAILED", "1000.00", entry);
		policy.payment("CLOSED", "1000.00", entry);
		policy.payment("PENDING", "1000.00", entry);
		assertThat(stateOfTheOnlyLine()).isEqualTo(LineState.IN_PROGRESS);

		policy.payment("SUCCEEDED", "1000.00", entry);
		assertThat(stateOfTheOnlyLine()).isEqualTo(LineState.SETTLED);
	}

	@Test
	void anAccountCountsOnlyItsOwnPolicy() {
		TestPolicy empty = new TestPolicy(jdbc);
		policy.payment("SUCCEEDED", "1000.00", addedFromJun15());

		assertThat(ledger.account(empty.id).lines()).isEmpty();
		assertThat(ledger.account(empty.id).paid()).isEqualTo("0.00");
	}

	@Test
	void anEntryIsReversedOnceWithTheExactOpposite() {
		LedgerEntry first = addedFromJun15();

		LedgerEntry reversal = reverse(policy, first);

		assertThat(reversal.type()).isEqualTo(REVERSAL);
		assertThat(reversal.amount()).isEqualTo("-1000.00");
		assertThat(reversal.calculation()).isEqualTo(FROM_JUN_15);
		assertThat(reversal.reversesId()).isEqualTo(first.id());
		assertThat(reversal.coverageVersionId()).isEqualTo(first.coverageVersionId());
		assertThat(ledger.latestCharge(addOn)).as("nothing left to correct").isEmpty();
		assertThatThrownBy(() -> reverse(policy, first)).isInstanceOf(LedgerConflictException.class);
	}

	@Test
	void theReversalOfAFeeBelongsToTheWholePolicyToo() {
		long event = policy.event("CANCELLED");
		LedgerEntry fee = inTransaction(
				() -> ledger.post(policy.id, null, event, EARLY_CANCELLATION_FEE, Charge.charge(fee()), TODAY));

		LedgerEntry reversal = reverse(policy, fee);

		assertThat(reversal.coverageVersionId()).isNull();
		assertThat(reversal.amount()).isEqualTo("-46.00");
	}

	/** $1,000.00 paid and settled, $35.00 being paid, and a premium of $1,825.00 still open. */
	@Test
	void theSummaryAddsUp() {
		policy.payment("SUCCEEDED", "1000.00", addedFromJun15());
		correct(correction(FROM_JUN_15, JUN_8), JUN_8);
		policy.payment("PENDING", "35.00", ledger.openLines(policy.id).toArray(LedgerEntry[]::new));
		long version = policy.version(policy.addOn(), LocalDate.of(2026, 1, 1));
		long event = policy.event("ISSUED");
		Calculation fullYear = proration(365, LocalDate.of(2026, 1, 1), "1825.0000000000", "1825.00");
		inTransaction(() -> ledger.post(policy.id, version, event, PREMIUM, Charge.charge(fullYear), TODAY));

		AccountSummary summary = ledger.summary(policy.id);

		assertThat(summary.balance()).isEqualTo("1860.00");
		assertThat(summary.inProgress()).isEqualTo("35.00");
		assertThat(summary.open()).isEqualTo("1825.00");
		assertThat(summary.amountDue()).isEqualTo("1825.00");
	}

	private LedgerEntry addedFromJun15() {
		long version = policy.version(addOn, JUN_15);
		long event = policy.event("COVERAGE_ADDED");
		return inTransaction(
				() -> ledger.post(policy.id, version, event, ENDORSEMENT, Charge.charge(FROM_JUN_15), TODAY));
	}

	/** Saves the new version, the event and both entries together, and returns the version. */
	private long correct(DateCorrection correction, LocalDate newDate) {
		return inTransaction(() -> {
			long version = policy.version(addOn, newDate);
			ledger.correctDate(policy.id, version, policy.event("DATE_CORRECTED"), correction, TODAY);
			return version;
		});
	}

	private LedgerEntry reverse(TestPolicy from, LedgerEntry entry) {
		return inTransaction(() -> ledger.reverse(from.id, entry.id(), from.event("WITHDRAWN"), TODAY));
	}

	private <T> T inTransaction(Supplier<T> action) {
		return transaction.execute(status -> action.get());
	}

	private BigDecimal openTotal() {
		return ledger.openLines(policy.id).stream().map(LedgerEntry::amount).reduce(BigDecimal::add).orElseThrow();
	}

	private LineState stateOfTheOnlyLine() {
		assertThat(ledger.account(policy.id).lines()).hasSize(1);
		return ledger.account(policy.id).lines().getFirst().state();
	}

	/** From the charge that the broker saw to the new date. */
	static DateCorrection correction(Calculation seen, LocalDate newDate) {
		return DateCorrection.of(Charge.charge(seen), new BigDecimal("1825.00"), YEAR_2026, newDate);
	}

	private static Calculation fee() {
		return new Percentage(new BigDecimal("10"), new BigDecimal("460.00"), new BigDecimal("46.0000000000"),
				new BigDecimal("46.00"));
	}

	private static Calculation proration(int days, LocalDate from, String unrounded, String result) {
		return new Proration(new BigDecimal("1825.00"), days, 365, from, LocalDate.of(2027, 1, 1),
				new BigDecimal(unrounded), new BigDecimal(result));
	}

}
