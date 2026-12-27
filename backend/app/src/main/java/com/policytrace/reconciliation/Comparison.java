package com.policytrace.reconciliation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

import com.policytrace.payment.PaymentGateway.Facts;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.payment.PaymentGateway.RefundFacts;
import com.policytrace.payment.PaymentGateway.RefundState;
import com.policytrace.payment.PaymentStatus;
import com.policytrace.policy.Wording;
import com.policytrace.pricing.Total;
import com.policytrace.reconciliation.OurRecords.OurPayment;
import com.policytrace.reconciliation.OurRecords.OurRefund;
import com.policytrace.refund.RefundPartStatus;

/**
 * Every payment and refund next to what Stripe says about it. Both sides count the money that has moved or is on its
 * way. The names are the contract with the frontend.
 */
record Comparison(Instant checkedAt, Sum payments, Sum refunds, long notMatching, List<Row> rows) {

	enum Kind {

		PAYMENT, REFUND

	}

	/** @param difference Stripe's amount minus ours */
	@Schema(name = "ComparisonSum")
	record Sum(long count, BigDecimal ours, BigDecimal stripe, BigDecimal difference) {
	}

	/**
	 * @param id of the payment or of the part of a refund. Null when we have no such record, so nothing can be checked
	 * @param stripeId null when Stripe has nothing for our record
	 */
	@Schema(name = "ComparisonRow")
	record Row(Kind kind, Long id, long policyId, String policyNumber, String customer, Instant date, boolean demo,
			String stripeId, BigDecimal ours, BigDecimal stripe, BigDecimal difference, boolean matches,
			String ourStatus, String stripeStatus) {
	}

	/**
	 * What one of the two says.
	 *
	 * @param state what is compared. Null when there is no record
	 * @param words the same for people
	 */
	private record Side(BigDecimal amount, Enum<?> state, String words) {
	}

	private static final BigDecimal NOTHING = Total.of(List.of());

	private static final Side NOT_AT_STRIPE = new Side(NOTHING, null, "Not found at Stripe");

	private static final Side NOT_IN_OUR_RECORDS = new Side(NOTHING, null, "Not in our records");

	private static final String DOLLARS = "usd";

	/** @param stripe by Stripe's id, without the ids it does not know */
	static Comparison of(Instant now, List<OurPayment> ours, Map<String, Facts> stripe) {
		List<Row> rows = new ArrayList<>();
		for (OurPayment payment : ours) {
			Facts facts = stripe.get(payment.stripeId());
			rows.add(payment(payment, facts));
			if (payment.status() == PaymentStatus.CLOSED) {
				rows.add(sentBack(payment, facts));
			}
			else {
				rows.addAll(refunds(payment, facts));
			}
		}
		rows.sort(Comparator.comparing(Row::matches).thenComparing(Row::date, Comparator.reverseOrder()));
		return new Comparison(now, sum(rows, Kind.PAYMENT), sum(rows, Kind.REFUND),
				rows.stream().filter(row -> !row.matches()).count(), rows);
	}

	/** One line for the integration log. */
	String summary() {
		boolean equal = payments.difference().signum() == 0 && refunds.difference().signum() == 0;
		String difference = equal ? "Difference " + Wording.money(NOTHING) + "."
				: "Difference in payments " + Wording.money(payments.difference()) + ", in refunds "
						+ Wording.money(refunds.difference()) + ".";
		String rows = notMatching == 0 ? "" : notMatching == 1 ? " 1 row does not match."
				: " " + notMatching + " rows do not match.";
		return "Compared " + count(payments, "payment") + " and " + count(refunds, "refund") + ". " + difference + rows;
	}

	private static String count(Sum sum, String name) {
		return sum.count() + " " + name + (sum.count() == 1 ? "" : "s");
	}

	private static Sum sum(List<Row> rows, Kind kind) {
		List<Row> ofKind = rows.stream().filter(row -> row.kind() == kind).toList();
		BigDecimal ours = Total.of(ofKind.stream().map(Row::ours).toList());
		BigDecimal stripe = Total.of(ofKind.stream().map(Row::stripe).toList());
		return new Sum(ofKind.size(), ours, stripe, difference(ours, stripe));
	}

	private static BigDecimal difference(BigDecimal ours, BigDecimal stripe) {
		return Total.of(List.of(stripe, ours.negate()));
	}

	// Payments

	private static Row payment(OurPayment payment, Facts facts) {
		boolean sentBack = payment.status() == PaymentStatus.CLOSED;
		Side ours = payment.status() == PaymentStatus.PENDING
				? new Side(NOTHING, PageState.Status.OPEN, "Waiting for payment")
				: new Side(payment.amount(), PageState.Status.PAID, sentBack ? "Paid, then sent back" : "Paid");
		Side stripe = facts == null ? NOT_AT_STRIPE : new Side(facts.received(), facts.status(), switch (facts.status()) {
			case PAID -> sentBack && !moving(facts).isEmpty() ? "Paid, then sent back" : "Paid";
			case OPEN -> "Waiting for payment";
			case CLOSED -> "Closed";
		});
		return row(Kind.PAYMENT, payment.id(), payment, payment.date(), payment.demo(), payment.stripeId(), ours, stripe,
				facts);
	}

	// Refunds

	/** We only know that the whole payment went back. We did not save which refund it was. */
	private static Row sentBack(OurPayment payment, Facts facts) {
		Side ours = new Side(payment.amount(), RefundState.Status.SUCCEEDED, "Sent back");
		List<RefundFacts> refunds = facts == null ? List.of() : facts.refunds();
		if (refunds.isEmpty()) {
			return row(Kind.REFUND, null, payment, payment.date(), payment.demo(), null, ours, NOT_AT_STRIPE, facts);
		}
		List<RefundFacts> moving = moving(facts);
		RefundState.Status state = moving.isEmpty() ? RefundState.Status.FAILED
				: moving.stream().allMatch(refund -> refund.status() == RefundState.Status.SUCCEEDED)
						? RefundState.Status.SUCCEEDED : RefundState.Status.PROCESSING;
		Side stripe = new Side(Total.of(moving.stream().map(RefundFacts::amount).toList()), state,
				state == RefundState.Status.SUCCEEDED ? "Sent back" : words(state));
		return row(Kind.REFUND, null, payment, payment.date(), payment.demo(),
				(moving.isEmpty() ? refunds : moving).getFirst().refundId(), ours, stripe, facts);
	}

	private static List<Row> refunds(OurPayment payment, Facts facts) {
		List<Row> rows = new ArrayList<>();
		List<RefundFacts> left = new ArrayList<>(facts == null ? List.of() : facts.refunds());
		for (OurRefund refund : payment.refunds()) {
			RefundFacts same = left.stream().filter(each -> isSame(refund, each)).findFirst().orElse(null);
			left.remove(same);
			rows.add(row(Kind.REFUND, refund.id(), payment, refund.date(), refund.demo(),
					same == null ? refund.stripeId() : same.refundId(), side(refund),
					same == null ? NOT_AT_STRIPE : side(same), facts));
		}
		// A failed one that we do not have moved no money. For example, an attempt before a part was sent again.
		left.stream()
			.filter(Comparison::isMoving)
			.forEach(refund -> rows.add(row(Kind.REFUND, null, payment, refund.createdAt(), false, refund.refundId(),
					NOT_IN_OUR_RECORDS, side(refund), facts)));
		return rows;
	}

	/** Without Stripe's id, the answer to our request got lost. Then our notes on the refund say which part it is. */
	private static boolean isSame(OurRefund ours, RefundFacts stripe) {
		return ours.stripeId() != null ? ours.stripeId().equals(stripe.refundId())
				: stripe.partId() != null && stripe.partId() == ours.id() && ours.attempt().equals(stripe.attempt());
	}

	private static Side side(OurRefund refund) {
		RefundState.Status state = RefundState.Status.valueOf(refund.status().name());
		return new Side(refund.status() == RefundPartStatus.FAILED ? NOTHING : refund.amount(), state, words(state));
	}

	private static Side side(RefundFacts refund) {
		return new Side(isMoving(refund) ? refund.amount() : NOTHING, refund.status(), words(refund.status()));
	}

	private static String words(RefundState.Status state) {
		return switch (state) {
			case SUCCEEDED -> "Refunded";
			case PROCESSING -> "On its way";
			case FAILED -> "Failed";
		};
	}

	private static List<RefundFacts> moving(Facts facts) {
		return facts.refunds().stream().filter(Comparison::isMoving).toList();
	}

	private static boolean isMoving(RefundFacts refund) {
		return refund.status() != RefundState.Status.FAILED;
	}

	private static Row row(Kind kind, Long id, OurPayment payment, Instant date, boolean demo, String stripeId,
			Side ours, Side stripe, Facts facts) {
		boolean dollars = facts == null || DOLLARS.equals(facts.currency());
		return new Row(kind, id, payment.policyId(), payment.policyNumber(), payment.customer(), date, demo, stripeId,
				ours.amount(), stripe.amount(), difference(ours.amount(), stripe.amount()),
				dollars && ours.state() == stripe.state() && ours.amount().compareTo(stripe.amount()) == 0,
				ours.words(),
				dollars ? stripe.words() : stripe.words() + " in " + facts.currency().toUpperCase(Locale.ROOT));
	}

}
