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

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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
import com.policytrace.pricing.Calculation;
import com.policytrace.pricing.Cancellation;
import com.policytrace.pricing.Cancellation.Covered;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.DateCorrection;
import com.policytrace.pricing.Percentage;
import com.policytrace.pricing.PriceCorrection;
import com.policytrace.pricing.Proration;
import com.policytrace.pricing.Term;
import com.policytrace.pricing.Term;

@IntegrationTest
class LedgerTest {

	static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);

	static final LocalDate JUN_8 = LocalDate.of(2026, 6, 8);

	static final LocalDate JUN_15 = LocalDate.of(2026, 6, 15);

	static final LocalDate JUN_20 = LocalDate.of(2026, 6, 20);

	static final LocalDate OCT_1 = LocalDate.of(2026, 10, 1);

	static final LocalDate TODAY = LocalDate.of(2026, 7, 6);

	static final Term YEAR_2026 = Term.oneYearFrom(JAN_1);

	/** The $1,825.00 add-on, with the amounts of SPEC 15 written out. */
	static final Calculation FROM_JUN_8 = proration(207, JUN_8, "1035.0000000000", "1035.00");

	static final Calculation FROM_JUN_15 = proration(200, JUN_15, "1000.0000000000", "1000.00");

	static final Calculation FROM_JUN_20 = proration(195, JUN_20, "975.0000000000", "975.00");

	static final Calculation FROM_OCT_1 = proration(92, OCT_1, "460.0000000000", "460.00");

	/** 10% of the unused $460.00. */
	static final Calculation FEE = new Percentage(new BigDecimal("10"), new BigDecimal("460.00"),
			new BigDecimal("46.0000000000"), new BigDecimal("46.00"));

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
		LedgerEntry charge = addedFromJun15();

		LedgerEntry credit = post(charge.coverageVersionId(), CANCELLATION_CREDIT, Charge.credit(FROM_OCT_1));
		LedgerEntry fee = post(null, EARLY_CANCELLATION_FEE, Charge.charge(FEE));

		assertThat(credit.amount()).isEqualTo("-460.00");
		assertThat(fee.amount()).isEqualTo("46.00");
		assertThat(fee.coverageVersionId()).isNull();
		assertThat(ledger.entries(policy.id)).containsExactly(charge, credit, fee);
		assertThat(ledger.latestCharge(addOn)).as("a credit is not a charge").contains(charge);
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

	/** The formula people see must have the price that is saved on the coverage. */
	@Test
	void anotherPriceIsRefusedUntilItIsSavedOnTheCoverage() {
		LedgerEntry first = addedFromJun15();
		PriceCorrection correction = PriceCorrection.of(first.charge(), new BigDecimal("3650.00"),
				Term.oneYearFrom(JAN_1));
		long version = policy.version(addOn, JUN_15);
		long event = policy.event("PRICE_CORRECTED");
		Supplier<Object> correct = () -> {
			ledger.correctPrice(policy.id, version, event, correction, TODAY);
			return null;
		};

		assertThatThrownBy(() -> inTransaction(correct)).isInstanceOf(IllegalArgumentException.class)
			.hasMessage("The charge does not match the dates and the yearly price of its coverage.");
		assertThat(ledger.entries(policy.id)).containsExactly(first);

		jdbc.sql("update coverages set annual_price = 3650.00 where id = ?").param(addOn).update();
		inTransaction(correct);
		assertThat(ledger.entries(policy.id))
			.extracting(LedgerEntry::type, LedgerEntry::amount, LedgerEntry::reversesId)
			.containsExactly(tuple(ENDORSEMENT, new BigDecimal("1000.00"), null),
					tuple(REVERSAL, new BigDecimal("-1000.00"), first.id()),
					tuple(REBILL, new BigDecimal("2000.00"), null));
	}

	@Test
	void aCoverageWithoutAChargeCannotBeCorrected() {
		addedFromJun15();
		long uncharged = policy.secondAddOn();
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
		for (EntryType type : List.of(PREMIUM, ENDORSEMENT)) {
			assertThatThrownBy(() -> post(version, type, Charge.charge(FROM_JUN_8)))
				.isInstanceOf(LedgerConflictException.class)
				.hasMessage("This coverage was already charged.");
		}
		assertThat(ledger.entries(policy.id)).containsExactly(first);

		reverse(policy, first);

		assertThat(ledger.latestCharge(addOn)).as("nothing left to correct").isEmpty();
		LedgerEntry again = post(version, ENDORSEMENT, Charge.charge(FROM_JUN_8));
		assertThat(ledger.latestCharge(addOn)).contains(again);
	}

	@Test
	void aCoverageIsCreditedOnlyOnceUntilThatCreditIsReversed() {
		long version = addedFromJun15().coverageVersionId();
		LedgerEntry credit = post(version, CANCELLATION_CREDIT, Charge.credit(FROM_OCT_1));

		assertThatThrownBy(() -> post(version, CANCELLATION_CREDIT, Charge.credit(FROM_OCT_1)))
			.isInstanceOf(LedgerConflictException.class)
			.hasMessage("This coverage was already credited.");
		assertThat(ledger.entries(policy.id)).hasSize(2);

		reverse(policy, credit);
		post(version, CANCELLATION_CREDIT, Charge.credit(FROM_OCT_1));
		assertThat(openTotal()).as("$1,000.00 charged and $460.00 credited once").isEqualTo("540.00");
	}

	@Test
	void aCoverageWithoutAValidChargeCannotBeCredited() {
		long uncharged = policy.version(policy.secondAddOn(), JUN_15);
		LedgerEntry charge = addedFromJun15();
		reverse(policy, charge);

		for (long version : List.of(uncharged, charge.coverageVersionId())) {
			assertThatThrownBy(() -> post(version, CANCELLATION_CREDIT, Charge.credit(FROM_OCT_1)))
				.isInstanceOf(LedgerConflictException.class)
				.hasMessage("This coverage has no charge to give back.");
		}
	}

	@Test
	void aPolicyHasOnlyOneFeeUntilThatFeeIsReversed() {
		LedgerEntry fee = post(null, EARLY_CANCELLATION_FEE, Charge.charge(FEE));

		assertThatThrownBy(() -> post(null, EARLY_CANCELLATION_FEE, Charge.charge(FEE)))
			.isInstanceOf(LedgerConflictException.class)
			.hasMessage("This policy already has an early cancellation fee.");

		LedgerEntry reversal = reverse(policy, fee);
		assertThat(reversal.amount()).isEqualTo("-46.00");
		assertThat(reversal.coverageVersionId()).as("it belongs to the whole policy, like the fee").isNull();
		post(null, EARLY_CANCELLATION_FEE, Charge.charge(FEE));
		assertThat(openTotal()).isEqualTo("46.00");
	}

	/** SPEC 4.7. The customer cancels on Mar 1. Later it turns out that the add-on started on Feb 1, not Jun 15. */
	@Test
	void aCorrectionAfterACancellationReplacesTheCreditAndTheFee() {
		long base = policy.coverage("GENERAL_LIABILITY", new BigDecimal("3650.00"));
		long baseVersion = policy.version(base, JAN_1);
		LedgerEntry premium = post(baseVersion, PREMIUM,
				Charge.charge(Proration.of(new BigDecimal("3650.00"), YEAR_2026, JAN_1)));
		LedgerEntry added = addedFromJun15();
		policy.payment("SUCCEEDED", "4650.00", premium, added);

		Cancellation cancellation = cancelledOnMar1(base, JUN_15);
		post(baseVersion, CANCELLATION_CREDIT, cancellation.credits().get(0).charge());
		LedgerEntry credit = post(added.coverageVersionId(), CANCELLATION_CREDIT,
				cancellation.credits().get(1).charge());
		LedgerEntry fee = post(null, EARLY_CANCELLATION_FEE, cancellation.fee().orElseThrow());
		assertThat(fee.amount()).isEqualTo("306.00");
		assertThat(ledger.summary(policy.id).credit()).isEqualTo("3754.00");

		LocalDate feb1 = LocalDate.of(2026, 2, 1);
		long newVersion = correct(correction(FROM_JUN_15, feb1), feb1);
		Cancellation recalculated = cancelledOnMar1(base, feb1);
		reverse(policy, credit);
		post(newVersion, CANCELLATION_CREDIT, recalculated.credits().get(1).charge());
		reverse(policy, fee);
		post(null, EARLY_CANCELLATION_FEE, recalculated.fee().orElseThrow());

		assertThat(ledger.entries(policy.id)).extracting(entry -> entry.type() + " " + entry.amount())
			.containsExactly("PREMIUM 3650.00", "ENDORSEMENT 1000.00", "CANCELLATION_CREDIT -3060.00",
					"CANCELLATION_CREDIT -1000.00", "EARLY_CANCELLATION_FEE 306.00", "REVERSAL -1000.00",
					"REBILL 1670.00", "REVERSAL 1000.00", "CANCELLATION_CREDIT -1530.00", "REVERSAL -306.00",
					"EARLY_CANCELLATION_FEE 459.00");
		assertThat(ledger.summary(policy.id).credit()).isEqualTo("3461.00");
	}

	/** Otherwise the explanation of an amount would contradict the coverage it belongs to. */
	@Test
	void aChargeMustMatchItsCoverageVersion() {
		long version = policy.version(addOn, JUN_15);
		String sentence = "The charge does not match the dates and the yearly price of its coverage.";

		assertWrongArgument(sentence, () -> post(version, ENDORSEMENT, Charge.charge(FROM_JUN_8)));
		assertWrongArgument(sentence, () -> post(version, PREMIUM,
				Charge.charge(Proration.of(new BigDecimal("1200.00"), YEAR_2026, JUN_15))));
		assertWrongArgument(sentence, () -> post(version, ENDORSEMENT, Charge.charge(FEE)));

		addedFromJun15();
		assertWrongArgument(sentence, () -> correct(correction(FROM_JUN_15, JUN_20), JUN_8));
		assertThat(ledger.entries(policy.id)).hasSize(1);
	}

	/** One year from the effective date instead of the policy term: $1,825.00 for 365 / 365 days, not $1,000.00. */
	@Test
	void aChargeForAnotherTermIsRefused() {
		Charge fullYear = Charge.charge(Proration.of(new BigDecimal("1825.00"), Term.oneYearFrom(JUN_15), JUN_15));
		assertThat(fullYear.amount()).isEqualTo("1825.00");
		long version = policy.version(addOn, JUN_15);
		String sentence = "The charge does not match the dates and the yearly price of its coverage.";

		assertWrongArgument(sentence, () -> post(version, PREMIUM, fullYear));
		assertWrongArgument(sentence, () -> post(version, ENDORSEMENT, fullYear));

		post(policy.version(addOn, JUN_8), ENDORSEMENT, Charge.charge(FROM_JUN_8));
		DateCorrection wrong = new DateCorrection(Charge.credit(FROM_JUN_8), fullYear, new BigDecimal("790.00"));
		assertWrongArgument(sentence, () -> correct(wrong, JUN_15));
		assertThat(ledger.entries(policy.id)).hasSize(1);
	}

	/** Calculated for Mar 1 while the add-on started on Jun 15. Then another broker moves it to Sep 1. */
	@Test
	void aCreditLargerThanTheChargeIsRefused() {
		addedFromJun15();
		Charge outdated = Charge.credit(FROM_JUN_15);
		LocalDate sep1 = LocalDate.of(2026, 9, 1);
		long version = correct(correction(FROM_JUN_15, sep1), sep1);
		LedgerEntry charge = ledger.latestCharge(addOn).orElseThrow();
		assertThat(charge.amount()).isEqualTo("610.00");

		assertThatThrownBy(() -> post(version, CANCELLATION_CREDIT, outdated))
			.isInstanceOf(LedgerConflictException.class)
			.hasMessage("The credit is larger than the charge it gives back.");

		assertThat(post(version, CANCELLATION_CREDIT, charge.charge().reversed()).amount()).isEqualTo("-610.00");
	}

	/** Its start date is free: a credit starts on the cancellation date or later. */
	@Test
	void aCreditMustMatchItsCoverageAndItsPolicy() {
		long version = addedFromJun15().coverageVersionId();
		String sentence = "The credit does not match the yearly price of its coverage and the end date of the policy.";
		BigDecimal yearlyPrice = new BigDecimal("1825.00");
		Term otherTerm = Term.oneYearFrom(JUN_8);

		assertWrongArgument(sentence, () -> post(version, CANCELLATION_CREDIT,
				Charge.credit(Proration.of(new BigDecimal("1200.00"), YEAR_2026, OCT_1))));
		assertWrongArgument(sentence, () -> post(version, CANCELLATION_CREDIT,
				Charge.credit(Proration.of(yearlyPrice, otherTerm, OCT_1))));
		assertWrongArgument(sentence, () -> post(version, CANCELLATION_CREDIT, Charge.credit(FEE)));
		assertThat(ledger.entries(policy.id)).hasSize(1);
	}

	@Test
	void wrongArgumentsAreExplained() {
		long version = addedFromJun15().coverageVersionId();
		long event = policy.event("CANCELLED");
		Charge credit = Charge.credit(FROM_JUN_15);
		Charge charge = Charge.charge(FROM_JUN_15);

		assertWrongArgument("The entry type is missing.", () -> post(version, null, charge));
		assertWrongArgument("The charge is missing.", () -> post(version, ENDORSEMENT, null));
		assertWrongArgument("The coverage version is missing.", () -> post(null, ENDORSEMENT, charge));
		assertWrongArgument("The coverage version is missing.", () -> post(null, CANCELLATION_CREDIT, credit));
		assertWrongArgument("The early cancellation fee belongs to the whole policy, not to one coverage.",
				() -> post(version, EARLY_CANCELLATION_FEE, Charge.charge(FEE)));
		assertWrongArgument("A charge must be above zero.", () -> post(version, ENDORSEMENT, credit));
		assertWrongArgument("A charge must be above zero.",
				() -> post(null, EARLY_CANCELLATION_FEE, Charge.credit(FEE)));
		assertWrongArgument("A cancellation credit must be below zero.",
				() -> post(version, CANCELLATION_CREDIT, charge));
		assertWrongArgument("The correction is missing.", () -> correct(null, JUN_8));
		assertWrongArgument("There is no policy -1.",
				() -> inTransaction(() -> ledger.reverse(-1, 1, event, TODAY)));
		assertWrongArgument("The business date is missing.", () -> inTransaction(
				() -> ledger.post(policy.id, version, event, CANCELLATION_CREDIT, credit, null)));
		for (EntryType type : List.of(REVERSAL, REBILL)) {
			assertWrongArgument("A " + type + " only comes from a correction or a reversal.",
					() -> post(version, type, charge));
		}
		assertThat(ledger.entries(policy.id)).hasSize(1);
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
		long version = policy.version(addOn, JUN_8);
		long event = policy.event("DATE_CORRECTED");
		TestPolicy other = new TestPolicy(jdbc);
		long otherEvent = other.event("DATE_CORRECTED");
		Charge charge = Charge.charge(FROM_JUN_8);
		DateCorrection correction = correction(FROM_JUN_15, JUN_8);

		String noEvent = "Policy " + policy.id + " has no event " + otherEvent + ".";
		assertWrongArgument(noEvent,
				() -> inTransaction(() -> ledger.post(policy.id, version, otherEvent, ENDORSEMENT, charge, TODAY)));
		assertWrongArgument(noEvent,
				() -> inTransaction(() -> ledger.reverse(policy.id, entry.id(), otherEvent, TODAY)));
		assertWrongArgument(noEvent, () -> transaction.executeWithoutResult(
				status -> ledger.correctDate(policy.id, version, otherEvent, correction, TODAY)));

		String noVersion = "Policy " + other.id + " has no coverage version " + version + ".";
		assertWrongArgument(noVersion,
				() -> inTransaction(() -> ledger.post(other.id, version, otherEvent, ENDORSEMENT, charge, TODAY)));
		assertWrongArgument(noVersion, () -> transaction.executeWithoutResult(
				status -> ledger.correctDate(other.id, version, otherEvent, correction, TODAY)));

		assertWrongArgument("Policy " + other.id + " has no ledger entry " + entry.id() + ".",
				() -> reverse(other, entry));
		assertThat(ledger.entries(other.id)).isEmpty();
		assertThat(ledger.entries(policy.id)).containsExactly(entry);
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
	@CsvSource({ "PENDING, 0.00, 1000.00", "SUCCEEDED, 0.00, 0.00", "FAILED, 1000.00, 0.00",
			"CLOSED, 1000.00, 0.00" })
	void aPaymentDecidesTheStateOfItsLines(String status, String open, String inProgress) {
		policy.payment(status, "1000.00", addedFromJun15());

		assertSummary(open, inProgress);
	}

	@ParameterizedTest
	@CsvSource({ "WAITING_FOR_CARD, 0.00, -1000.00", "PROCESSING, 0.00, -1000.00", "SUCCEEDED, 0.00, 0.00",
			"FAILED, -1000.00, 0.00", "CLOSED, -1000.00, 0.00" })
	void aRefundDecidesTheStateOfItsLines(String status, String open, String inProgress) {
		LedgerEntry charge = addedFromJun15();
		policy.payment("SUCCEEDED", "1000.00", charge);
		policy.refund(status, "1000.00",
				post(charge.coverageVersionId(), CANCELLATION_CREDIT, Charge.credit(FROM_JUN_15)));

		assertSummary(open, inProgress);
	}

	@Test
	void aLineIsSettledByTheTryThatSucceeded() {
		LedgerEntry entry = addedFromJun15();
		policy.payment("FAILED", "1000.00", entry);
		policy.payment("CLOSED", "1000.00", entry);
		policy.payment("PENDING", "1000.00", entry);
		assertSummary("0.00", "1000.00");

		policy.payment("SUCCEEDED", "1000.00", entry);
		assertSummary("0.00", "0.00");
	}

	@Test
	void aSummaryCountsOnlyItsOwnPolicy() {
		policy.payment("SUCCEEDED", "1000.00", addedFromJun15());
		policy = new TestPolicy(jdbc);

		assertSummary("0.00", "0.00");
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
		assertThatThrownBy(() -> reverse(policy, first)).isInstanceOf(LedgerConflictException.class);
	}

	/** $1,000.00 paid and settled, $35.00 being paid, and a premium of $1,825.00 still open. */
	@Test
	void theSummaryAddsUp() {
		policy.payment("SUCCEEDED", "1000.00", addedFromJun15());
		correct(correction(FROM_JUN_15, JUN_8), JUN_8);
		policy.payment("PENDING", "35.00", ledger.openLines(policy.id).toArray(LedgerEntry[]::new));
		Calculation fullYear = proration(365, JAN_1, "1825.0000000000", "1825.00");
		post(policy.version(policy.secondAddOn(), JAN_1), PREMIUM, Charge.charge(fullYear));

		AccountSummary summary = ledger.summary(policy.id);

		assertThat(summary.balance()).isEqualTo("1860.00");
		assertThat(summary.inProgress()).isEqualTo("35.00");
		assertThat(summary.open()).isEqualTo("1825.00");
		assertThat(summary.amountDue()).isEqualTo("1825.00");
	}

	private LedgerEntry addedFromJun15() {
		return post(policy.version(addOn, JUN_15), ENDORSEMENT, Charge.charge(FROM_JUN_15));
	}

	private LedgerEntry post(Long version, EntryType type, Charge charge) {
		return inTransaction(() -> ledger.post(policy.id, version, policy.event("TEST"), type, charge, TODAY));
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

	/** One line shows its state here: open and in progress are zero once it is settled. */
	private void assertSummary(String open, String inProgress) {
		AccountSummary summary = ledger.summary(policy.id);
		assertThat(summary.open()).isEqualTo(open);
		assertThat(summary.inProgress()).isEqualTo(inProgress);
		assertThat(ledger.openLines(policy.id)).hasSize(summary.open().signum() == 0 ? 0 : 1);
	}

	private static void assertWrongArgument(String sentence, ThrowingCallable action) {
		assertThatThrownBy(action).isInstanceOf(IllegalArgumentException.class).hasMessage(sentence);
	}

	/** The customer cancels the $3,650.00 base cover and the add-on. */
	private Cancellation cancelledOnMar1(long base, LocalDate addOnFrom) {
		return Cancellation.of(YEAR_2026, LocalDate.of(2026, 3, 1), CancelledBy.CUSTOMER,
				List.of(new Covered(base, new BigDecimal("3650.00"), JAN_1),
						new Covered(addOn, new BigDecimal("1825.00"), addOnFrom)));
	}

	/** From the charge that the broker saw to the new date. */
	static DateCorrection correction(Calculation seen, LocalDate newDate) {
		return DateCorrection.of(Charge.charge(seen), new BigDecimal("1825.00"), YEAR_2026, newDate);
	}

	private static Calculation proration(int days, LocalDate from, String unrounded, String result) {
		return new Proration(new BigDecimal("1825.00"), days, 365, from, LocalDate.of(2027, 1, 1),
				new BigDecimal(unrounded), new BigDecimal(result));
	}

}
