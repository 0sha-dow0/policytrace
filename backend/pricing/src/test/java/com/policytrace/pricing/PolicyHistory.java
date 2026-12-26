package com.policytrace.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.policytrace.pricing.AccountSummary.Line;
import com.policytrace.pricing.AccountSummary.LineState;
import com.policytrace.pricing.Cancellation.CoverageCredit;
import com.policytrace.pricing.Cancellation.Covered;

/**
 * A made-up policy that lives through SPEC 4.3 to 4.6, one random step at a time. It plays the part of the ledger,
 * and every amount comes from the pricing classes. It writes down each step, so a person can redo a failed case by
 * hand. The same seed always gives the same history.
 */
final class PolicyHistory {

	/** A charged coverage. The first one is the main cover, and its date never changes. */
	static final class Coverage {

		final long id;

		final BigDecimal yearlyPrice;

		LocalDate effectiveDate;

		Coverage(long id, BigDecimal yearlyPrice, LocalDate effectiveDate) {
			this.id = id;
			this.yearlyPrice = yearlyPrice;
			this.effectiveDate = effectiveDate;
		}

	}

	/** A ledger line. Only its state changes, never its amount. */
	static final class Entry {

		final String type;

		final Coverage coverage;

		final Charge charge;

		LineState state = LineState.OPEN;

		boolean reversed;

		Entry(String type, Coverage coverage, Charge charge) {
			this.type = type;
			this.coverage = coverage;
			this.charge = charge;
		}

	}

	/** A payment or refund under way, with the lines it reserves. */
	record Transfer(BigDecimal amount, List<Entry> lines) {
	}

	private enum Status {

		AWAITING_PAYMENT, ACTIVE, CANCELLED, WITHDRAWN

	}

	private static final int MOST_COVERAGES = 4;

	private final Random random;

	private final StringBuilder story = new StringBuilder();

	private int steps;

	private Status status = Status.AWAITING_PAYMENT;

	private boolean waitingForCard;

	Term term;

	final List<Coverage> coverages = new ArrayList<>();

	final List<Entry> entries = new ArrayList<>();

	BigDecimal paid = Money.ZERO;

	BigDecimal refunded = Money.ZERO;

	/** Null when no payment is under way. */
	Transfer payment;

	/** Null when no refund is under way. */
	Transfer refund;

	LocalDate cancelledOn;

	CancelledBy cancelledBy;

	PolicyHistory(long seed) {
		this.random = new Random(seed);
	}

	// Steps

	void issue() {
		// One in ten starts on Feb 29. The others start between 2024 and 2031, so some terms include Feb 29.
		LocalDate start = random.nextInt(10) == 0 ? LocalDate.of(2028, 2, 29)
				: LocalDate.of(2024, 1, 1).plusDays(random.nextInt(8 * 365));
		term = Term.oneYearFrom(start);
		BasePremium premium = BasePremium.of(randomMoney(10_000, 2_000_000), pick(BusinessType.values()),
				pick(CoverageLimit.values()));
		Coverage main = new Coverage(1, premium.yearlyPrice(), start);
		coverages.add(main);
		tell("Policy issued for " + term.start() + " to " + term.end() + ". Main cover: " + premium.formula());
		post("PREMIUM", main, Charge.charge(Proration.of(main.yearlyPrice, term, start)));
	}

	/** Issued, paid, and with at least one added coverage, so there is a date to correct. */
	void issueWithAnAddedCoverage() {
		issue();
		startPayment();
		paymentSucceeds();
		addCoverage();
	}

	void randomStep() {
		List<Runnable> possible = moneySteps();
		if (status == Status.AWAITING_PAYMENT && payment == null && random.nextInt(10) == 0) {
			possible = List.of(this::withdraw);
		}
		if (status == Status.ACTIVE) {
			if (coverages.size() < MOST_COVERAGES) {
				possible.add(this::addCoverage);
			}
			if (coverages.size() > 1) {
				possible.add(this::correctAnyDate);
			}
			if (random.nextInt(10) == 0) {
				possible = List.of(this::cancel);
			}
		}
		possible.get(random.nextInt(possible.size())).run();
	}

	/** Pays, or refunds, one step. Does nothing when no money is owed either way. */
	void randomMoneyStep() {
		List<Runnable> possible = moneySteps();
		if (!possible.isEmpty()) {
			possible.get(random.nextInt(possible.size())).run();
		}
	}

	private List<Runnable> moneySteps() {
		List<Runnable> possible = new ArrayList<>();
		if (payment != null) {
			possible.add(this::paymentSucceeds);
			possible.add(this::paymentFails);
		}
		else if (summary().amountDue().signum() > 0) {
			possible.add(this::startPayment);
		}
		if (refund != null && waitingForCard) {
			possible.add(this::chooseCard);
		}
		else if (refund != null) {
			possible.add(this::refundSucceeds);
			possible.add(this::refundFails);
		}
		else if (summary().credit().signum() > 0) {
			possible.add(this::startRefund);
		}
		return possible;
	}

	/** Cancelled or withdrawn, with nothing left to pay, to refund or to wait for. */
	boolean isOver() {
		return (status == Status.CANCELLED || status == Status.WITHDRAWN) && moneySteps().isEmpty();
	}

	boolean isActive() {
		return status == Status.ACTIVE;
	}

	private void addCoverage() {
		closeWhatIsWaiting();
		BigDecimal yearlyPrice = random.nextBoolean() ? pick(AddOn.values()).yearlyPrice() : randomMoney(100, 5_000);
		Coverage added = new Coverage(coverages.size() + 1, yearlyPrice, randomCoveredDay());
		coverages.add(added);
		tell("Coverage " + added.id + " added from " + added.effectiveDate + ", " + text(yearlyPrice) + " a year");
		post("ENDORSEMENT", added, Charge.charge(Proration.of(yearlyPrice, term, added.effectiveDate)));
	}

	private void correctAnyDate() {
		Coverage coverage = anyAddedCoverage();
		correct(coverage, anotherDay(coverage));
	}

	void correct(Coverage coverage, LocalDate newDate) {
		closeWhatIsWaiting();
		Entry latest = latestValidCharge(coverage);
		DateCorrection correction = DateCorrection.of(latest.charge, coverage.yearlyPrice, term, newDate);
		tell("Coverage " + coverage.id + " corrected from " + coverage.effectiveDate + " to " + newDate
				+ ", difference " + text(correction.difference()));
		coverage.effectiveDate = newDate;
		latest.reversed = true;
		post("REVERSAL", coverage, correction.reversal());
		post("REBILL", coverage, correction.rebill());
	}

	void cancel() {
		closeWhatIsWaiting();
		cancelledOn = randomCancellationDay();
		cancelledBy = pick(CancelledBy.values());
		status = Status.CANCELLED;
		Cancellation cancellation = Cancellation.of(term, cancelledOn, cancelledBy,
				coverages.stream().map(c -> new Covered(c.id, c.yearlyPrice, c.effectiveDate)).toList());
		tell("Cancelled on " + cancelledOn + " by " + cancelledBy + ", total " + text(cancellation.total()));
		for (CoverageCredit credit : cancellation.credits()) {
			post("CANCELLATION_CREDIT", coverages.get((int) credit.coverageId() - 1), credit.charge());
		}
		cancellation.fee().ifPresent(fee -> post("EARLY_CANCELLATION_FEE", null, fee));
		if (refund == null && summary().credit().signum() > 0) {
			startRefund();
		}
	}

	/** Never paid, so never active: every charge is taken back. */
	private void withdraw() {
		status = Status.WITHDRAWN;
		tell("Withdrawn before the first payment");
		for (Entry entry : List.copyOf(entries)) {
			entry.reversed = true;
			post("REVERSAL", entry.coverage, entry.charge.reversed());
		}
	}

	private void startPayment() {
		payment = reserveOpenLines(summary().amountDue());
		tell("Payment started: " + text(payment.amount));
	}

	private void paymentSucceeds() {
		tell("Payment succeeded: " + text(payment.amount));
		paid = paid.add(payment.amount);
		mark(payment, LineState.SETTLED);
		payment = null;
		if (status == Status.AWAITING_PAYMENT) {
			status = Status.ACTIVE;
		}
	}

	private void paymentFails() {
		tell("Payment failed: " + text(payment.amount));
		mark(payment, LineState.OPEN);
		payment = null;
	}

	private void startRefund() {
		refund = reserveOpenLines(summary().credit());
		waitingForCard = true;
		tell("Refund started, waiting for a card: " + text(refund.amount));
	}

	private void chooseCard() {
		tell("Card chosen for the refund: " + text(refund.amount));
		waitingForCard = false;
	}

	private void refundSucceeds() {
		tell("Refund succeeded: " + text(refund.amount));
		refunded = refunded.add(refund.amount);
		mark(refund, LineState.SETTLED);
		refund = null;
	}

	private void refundFails() {
		tell("Refund failed: " + text(refund.amount));
		mark(refund, LineState.OPEN);
		refund = null;
	}

	/** Before a change, an open payment page and a refund without a card are closed (SPEC 4.8 and 9). */
	private void closeWhatIsWaiting() {
		if (payment != null && random.nextInt(4) == 0) {
			tell("The customer already paid, so that is recorded before the change");
			paymentSucceeds();
		}
		if (payment != null) {
			tell("Payment page closed, because the policy changes: " + text(payment.amount));
			mark(payment, LineState.OPEN);
			payment = null;
		}
		if (refund != null && waitingForCard) {
			tell("Refund request closed, because the policy changes: " + text(refund.amount));
			mark(refund, LineState.OPEN);
			refund = null;
		}
	}

	// The pretend ledger

	private void post(String type, Coverage coverage, Charge charge) {
		entries.add(new Entry(type, coverage, charge));
		story.append("      ").append(type).append(coverage == null ? "" : ", coverage " + coverage.id).append(": ")
			.append(text(charge.amount())).append("   (").append(charge.calculation().formula()).append(")\n");
	}

	private Entry latestValidCharge(Coverage coverage) {
		return entries.reversed().stream()
			.filter(entry -> entry.coverage == coverage && !entry.reversed && !entry.type.equals("REVERSAL"))
			.findFirst().orElseThrow();
	}

	private Transfer reserveOpenLines(BigDecimal amount) {
		Transfer transfer = new Transfer(amount,
				entries.stream().filter(entry -> entry.state == LineState.OPEN).toList());
		mark(transfer, LineState.IN_PROGRESS);
		return transfer;
	}

	private static void mark(Transfer transfer, LineState state) {
		transfer.lines.forEach(line -> line.state = state);
	}

	AccountSummary summary() {
		return AccountSummary.of(
				entries.stream().map(entry -> new Line(entry.charge.amount(), entry.state)).toList(), paid, refunded);
	}

	// Random choices

	Coverage anyAddedCoverage() {
		return coverages.get(1 + random.nextInt(coverages.size() - 1));
	}

	LocalDate anotherDay(Coverage coverage) {
		LocalDate day = randomCoveredDay();
		return day.equals(coverage.effectiveDate) ? anotherDay(coverage) : day;
	}

	int numberFrom1To(int most) {
		return 1 + random.nextInt(most);
	}

	/** The first and the last covered day come up more often, because mistakes hide there. */
	private LocalDate randomCoveredDay() {
		return switch (random.nextInt(12)) {
			case 0 -> term.start();
			case 1 -> term.end().minusDays(1);
			default -> term.start().plusDays(random.nextInt(term.days()));
		};
	}

	private LocalDate randomCancellationDay() {
		return random.nextInt(12) == 0 ? term.end() : randomCoveredDay();
	}

	private BigDecimal randomMoney(int fromDollars, int toDollars) {
		return BigDecimal.valueOf(random.nextLong(fromDollars * 100L, toDollars * 100L), 2);
	}

	private <T> T pick(T[] values) {
		return values[random.nextInt(values.length)];
	}

	// The story

	private void tell(String step) {
		steps++;
		story.append(String.format("%4d. %s%n", steps, step));
	}

	String story() {
		return story.toString();
	}

	private static String text(BigDecimal amount) {
		return (amount.signum() < 0 ? "-" : "") + Money.text(amount.abs());
	}

}
