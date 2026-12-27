package com.policytrace.reconciliation;

import static com.policytrace.payment.PaymentGateway.PageState.Status.CLOSED;
import static com.policytrace.payment.PaymentGateway.PageState.Status.OPEN;
import static com.policytrace.payment.PaymentGateway.PageState.Status.PAID;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.FAILED;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.PROCESSING;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.SUCCEEDED;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.policytrace.payment.PaymentGateway.Facts;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.payment.PaymentGateway.RefundFacts;
import com.policytrace.payment.PaymentGateway.RefundState;
import com.policytrace.payment.PaymentStatus;
import com.policytrace.reconciliation.Comparison.Row;
import com.policytrace.reconciliation.Comparison.Sum;
import com.policytrace.reconciliation.OurRecords.OurPayment;
import com.policytrace.reconciliation.OurRecords.OurRefund;
import com.policytrace.refund.RefundPartStatus;

/** Every line of the table in the contract, with the amounts worked out by hand. No database and no web. */
class ComparisonTest {

	static final Instant NOON = Instant.parse("2026-12-27T12:00:00Z");

	static final Instant ATTEMPT = Instant.parse("2026-12-20T08:00:00.123456Z");

	final List<OurPayment> ours = new ArrayList<>();

	final Map<String, Facts> stripe = new HashMap<>();

	@Test
	void aPaymentThatIsPaidOnBothSidesMatches() {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "9125.00"));
		stripe.put("pi_1", paid("9125.00"));

		assertThat(only()).isEqualTo(new Row(Comparison.Kind.PAYMENT, 1L, 7, "GL-100001", "Rosewood Bakery", NOON, false,
				"pi_1", new BigDecimal("9125.00"), new BigDecimal("9125.00"), new BigDecimal("0.00"), true, "Paid",
				"Paid"));
	}

	/** A minus means that Stripe has less than we think. */
	@ParameterizedTest
	@CsvSource({ "9125.01, 0.01", "9124.99, -0.01", "0.00, -9125.00" })
	void aWrongAmountNeverMatches(String atStripe, String difference) {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "9125.00"));
		stripe.put("pi_1", paid(atStripe));

		assertThat(inWords()).containsExactly(
				"PAYMENT 1 pi_1: 9125.00 Paid, " + atStripe + " Paid, difference " + difference + ", DOES NOT MATCH");
	}

	@Test
	void theSameNumberInAnotherCurrencyDoesNotMatch() {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "100.00", part(5, RefundPartStatus.SUCCEEDED, "35.00", "re_1")));
		stripe.put("pi_1", new Facts(PAID, new BigDecimal("100.00"), "eur", List.of(refund("re_1", SUCCEEDED, "35.00"))));

		assertThat(inWords()).containsExactly(
				"PAYMENT 1 pi_1: 100.00 Paid, 100.00 Paid in EUR, difference 0.00, DOES NOT MATCH",
				"REFUND 5 re_1: 35.00 Refunded, 35.00 Refunded in EUR, difference 0.00, DOES NOT MATCH");
	}

	@Test
	void whatStripeDoesNotKnowIsNotFound() {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "100.00", part(5, RefundPartStatus.SUCCEEDED, "35.00", "re_1")));
		ours.add(payment(2, PaymentStatus.SUCCEEDED, "50.00", part(6, RefundPartStatus.SUCCEEDED, "20.00", "re_2")));
		stripe.put("pi_2", paid("50.00", refund("re_3", FAILED, "20.00")));

		assertThat(inWords()).containsExactly(
				"PAYMENT 1 pi_1: 100.00 Paid, 0.00 Not found at Stripe, difference -100.00, DOES NOT MATCH",
				"REFUND 5 re_1: 35.00 Refunded, 0.00 Not found at Stripe, difference -35.00, DOES NOT MATCH",
				"REFUND 6 re_2: 20.00 Refunded, 0.00 Not found at Stripe, difference -20.00, DOES NOT MATCH",
				"PAYMENT 2 pi_2: 50.00 Paid, 50.00 Paid, difference 0.00, matches");
	}

	@Test
	void aPageThatIsNotPaidCountsNothingYet() {
		ours.add(payment(1, PaymentStatus.PENDING, "100.00"));
		stripe.put("pi_1", new Facts(OPEN, new BigDecimal("0.00"), "usd", List.of()));

		assertThat(inWords()).containsExactly(
				"PAYMENT 1 pi_1: 0.00 Waiting for payment, 0.00 Waiting for payment, difference 0.00, matches");
	}

	@Test
	void aPageThatWasPaidOrClosedWithoutUsHearingOfItDoesNotMatch() {
		ours.add(payment(1, PaymentStatus.PENDING, "100.00"));
		ours.add(payment(2, PaymentStatus.PENDING, "200.00"));
		stripe.put("pi_1", paid("100.00"));
		stripe.put("pi_2", new Facts(CLOSED, new BigDecimal("0.00"), "usd", List.of()));

		assertThat(inWords()).containsExactly(
				"PAYMENT 1 pi_1: 0.00 Waiting for payment, 100.00 Paid, difference 100.00, DOES NOT MATCH",
				"PAYMENT 2 pi_2: 0.00 Waiting for payment, 0.00 Closed, difference 0.00, DOES NOT MATCH");
	}

	/** Our words first, then Stripe's. The amounts can be equal while the two do not agree on what happened. */
	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "SUCCEEDED  | SUCCEEDED  | 35.00 Refunded, 35.00 Refunded, difference 0.00, matches",
					"PROCESSING | PROCESSING | 35.00 On its way, 35.00 On its way, difference 0.00, matches",
					"FAILED     | FAILED     | 0.00 Failed, 0.00 Failed, difference 0.00, matches",
					"PROCESSING | SUCCEEDED  | 35.00 On its way, 35.00 Refunded, difference 0.00, DOES NOT MATCH",
					"SUCCEEDED  | PROCESSING | 35.00 Refunded, 35.00 On its way, difference 0.00, DOES NOT MATCH",
					"SUCCEEDED  | FAILED     | 35.00 Refunded, 0.00 Failed, difference -35.00, DOES NOT MATCH",
					"PROCESSING | FAILED     | 35.00 On its way, 0.00 Failed, difference -35.00, DOES NOT MATCH",
					"FAILED     | SUCCEEDED  | 0.00 Failed, 35.00 Refunded, difference 35.00, DOES NOT MATCH" })
	void aRefundMatchesOnlyWhenBothSidesSayTheSame(RefundPartStatus our, RefundState.Status theirs, String expected) {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "100.00", part(5, our, "35.00", "re_1")));
		stripe.put("pi_1", paid("100.00", refund("re_1", theirs, "35.00")));

		assertThat(inWords()).contains("REFUND 5 re_1: " + expected)
			.contains("PAYMENT 1 pi_1: 100.00 Paid, 100.00 Paid, difference 0.00, matches")
			.hasSize(2);
	}

	/** The answer to our request got lost, so we do not know Stripe's id. */
	@Test
	void aRefundWithoutAnIdIsFoundByOurNotes() {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "100.00", part(5, RefundPartStatus.PROCESSING, "35.00", null)));
		stripe.put("pi_1", paid("100.00", new RefundFacts("re_old", new BigDecimal("35.00"), FAILED, NOON, 5L,
				ATTEMPT.minusSeconds(60)), new RefundFacts("re_1", new BigDecimal("35.00"), PROCESSING, NOON, 5L, ATTEMPT)));

		assertThat(inWords()).containsExactly("PAYMENT 1 pi_1: 100.00 Paid, 100.00 Paid, difference 0.00, matches",
				"REFUND 5 re_1: 35.00 On its way, 35.00 On its way, difference 0.00, matches");
	}

	@Test
	void aRefundThatNeverReachedStripeIsNotFound() {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "100.00", part(5, RefundPartStatus.PROCESSING, "35.00", null)));
		stripe.put("pi_1", paid("100.00"));

		assertThat(inWords()).first()
			.isEqualTo("REFUND 5 null: 35.00 On its way, 0.00 Not found at Stripe, difference -35.00, DOES NOT MATCH");
	}

	@Test
	void aRefundThatWeDoNotHaveIsShownUnlessItFailed() {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "100.00", part(5, RefundPartStatus.SUCCEEDED, "35.00", "re_1")));
		stripe.put("pi_1",
				paid("100.00", refund("re_4", FAILED, "20.00"), refund("re_3", PROCESSING, "7.00"),
						refund("re_2", SUCCEEDED, "5.00"), refund("re_1", SUCCEEDED, "35.00")));

		assertThat(inWords()).containsExactly(
				"REFUND null re_3: 0.00 Not in our records, 7.00 On its way, difference 7.00, DOES NOT MATCH",
				"REFUND null re_2: 0.00 Not in our records, 5.00 Refunded, difference 5.00, DOES NOT MATCH",
				"PAYMENT 1 pi_1: 100.00 Paid, 100.00 Paid, difference 0.00, matches",
				"REFUND 5 re_1: 35.00 Refunded, 35.00 Refunded, difference 0.00, matches");
	}

	@Test
	void aPaymentThatWasSentBackIsAPaymentAndARefund() {
		ours.add(payment(1, PaymentStatus.CLOSED, "100.00"));
		stripe.put("pi_1", paid("100.00", refund("re_1", SUCCEEDED, "100.00")));

		assertThat(inWords()).containsExactly(
				"PAYMENT 1 pi_1: 100.00 Paid, then sent back, 100.00 Paid, then sent back, difference 0.00, matches",
				"REFUND null re_1: 100.00 Sent back, 100.00 Sent back, difference 0.00, matches");
	}

	/** Someone had already refunded a part by hand, so our own refund was only the rest. */
	@Test
	void aPaymentThatWentBackInTwoRefundsIsOneRow() {
		ours.add(payment(1, PaymentStatus.CLOSED, "100.00"));
		stripe.put("pi_1", paid("100.00", refund("re_2", SUCCEEDED, "60.00"), refund("re_1", SUCCEEDED, "40.00")));

		assertThat(inWords()).last()
			.isEqualTo("REFUND null re_2: 100.00 Sent back, 100.00 Sent back, difference 0.00, matches");
	}

	@Test
	void moneyThatDidNotReallyGoBackDoesNotMatch() {
		ours.add(payment(1, PaymentStatus.CLOSED, "100.00"));
		String payment = "PAYMENT 1 pi_1: 100.00 Paid, then sent back, 100.00 Paid, difference 0.00, matches";

		stripe.put("pi_1", paid("100.00", refund("re_1", FAILED, "100.00")));
		assertThat(inWords()).containsExactly(
				"REFUND null re_1: 100.00 Sent back, 0.00 Failed, difference -100.00, DOES NOT MATCH", payment);

		stripe.put("pi_1", paid("100.00"));
		assertThat(inWords()).containsExactly(
				"REFUND null null: 100.00 Sent back, 0.00 Not found at Stripe, difference -100.00, DOES NOT MATCH",
				payment);

		stripe.put("pi_1", paid("100.00", refund("re_1", PROCESSING, "100.00")));
		assertThat(inWords()).first()
			.isEqualTo("REFUND null re_1: 100.00 Sent back, 100.00 On its way, difference 0.00, DOES NOT MATCH");
	}

	@Test
	void theSumsAddUpEachKindAndTheLogGetsOneSentence() {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "9125.00", part(5, RefundPartStatus.SUCCEEDED, "35.00", "re_1")));
		ours.add(payment(2, PaymentStatus.CLOSED, "1000.50"));
		ours.add(payment(3, PaymentStatus.PENDING, "80.00"));
		stripe.put("pi_1", paid("9125.00", refund("re_1", SUCCEEDED, "35.00")));
		stripe.put("pi_2", paid("1000.50", refund("re_2", SUCCEEDED, "1000.50")));
		stripe.put("pi_3", new Facts(OPEN, new BigDecimal("0.00"), "usd", List.of()));

		Comparison equal = compare();
		assertThat(equal.checkedAt()).isEqualTo(NOON);
		assertThat(equal.payments()).isEqualTo(sum(3, "10125.50", "10125.50", "0.00"));
		assertThat(equal.refunds()).isEqualTo(sum(2, "1035.50", "1035.50", "0.00"));
		assertThat(equal.notMatching()).isZero();
		assertThat(equal.summary()).isEqualTo("Compared 3 payments and 2 refunds. Difference $0.00.");

		stripe.put("pi_1", paid("9100.00", refund("re_1", FAILED, "35.00")));
		Comparison different = compare();
		assertThat(different.payments()).isEqualTo(sum(3, "10125.50", "10100.50", "-25.00"));
		assertThat(different.refunds()).isEqualTo(sum(2, "1035.50", "1000.50", "-35.00"));
		assertThat(different.notMatching()).isEqualTo(2);
		assertThat(different.summary()).isEqualTo("Compared 3 payments and 2 refunds. Difference in payments -$25.00, "
				+ "in refunds -$35.00. 2 rows do not match.");
	}

	/** Two mistakes can cancel each other out in the sum. The rows still say so. */
	@Test
	void aSumOfZeroDoesNotHideWrongRows() {
		ours.add(payment(1, PaymentStatus.SUCCEEDED, "100.00"));
		ours.add(payment(2, PaymentStatus.SUCCEEDED, "100.00"));
		stripe.put("pi_1", paid("95.00"));
		stripe.put("pi_2", paid("105.00"));

		assertThat(compare().payments()).isEqualTo(sum(2, "200.00", "200.00", "0.00"));
		assertThat(compare().summary())
			.isEqualTo("Compared 2 payments and 0 refunds. Difference $0.00. 2 rows do not match.");
	}

	@Test
	void withoutAnyPaymentTheSumsAreZero() {
		assertThat(compare()).isEqualTo(
				new Comparison(NOON, sum(0, "0.00", "0.00", "0.00"), sum(0, "0.00", "0.00", "0.00"), 0, List.of()));
	}

	@Test
	void rowsThatDoNotMatchComeFirstThenTheNewest() {
		ours.add(payment(1, NOON.minusSeconds(30)));
		ours.add(payment(2, NOON.minusSeconds(10)));
		ours.add(payment(3, NOON.minusSeconds(40)));
		ours.add(payment(4, NOON.minusSeconds(20)));
		stripe.put("pi_1", paid("100.00"));
		stripe.put("pi_2", paid("100.00"));

		assertThat(compare().rows()).extracting(Row::id).containsExactly(4L, 3L, 2L, 1L);
	}

	private Comparison compare() {
		return Comparison.of(NOON, ours, stripe);
	}

	private Row only() {
		assertThat(compare().rows()).hasSize(1);
		return compare().rows().getFirst();
	}

	private List<String> inWords() {
		return compare().rows()
			.stream()
			.map(row -> "%s %s %s: %s %s, %s %s, difference %s, %s".formatted(row.kind(), row.id(), row.stripeId(),
					row.ours(), row.ourStatus(), row.stripe(), row.stripeStatus(), row.difference(),
					row.matches() ? "matches" : "DOES NOT MATCH"))
			.toList();
	}

	private static OurPayment payment(long id, PaymentStatus status, String amount, OurRefund... refunds) {
		return new OurPayment(id, 7, "GL-100001", "Rosewood Bakery", NOON, false, status, new BigDecimal(amount),
				"pi_" + id, List.of(refunds));
	}

	private static OurPayment payment(long id, Instant date) {
		return new OurPayment(id, 7, "GL-100001", "Rosewood Bakery", date, false, PaymentStatus.SUCCEEDED,
				new BigDecimal("100.00"), "pi_" + id, List.of());
	}

	private static OurRefund part(long id, RefundPartStatus status, String amount, String stripeId) {
		return new OurRefund(id, 1, NOON, false, status, new BigDecimal(amount), stripeId, ATTEMPT);
	}

	private static Facts paid(String amount, RefundFacts... refunds) {
		return new Facts(PageState.Status.PAID, new BigDecimal(amount), "usd", List.of(refunds));
	}

	private static RefundFacts refund(String id, RefundState.Status status, String amount) {
		return new RefundFacts(id, new BigDecimal(amount), status, NOON, null, null);
	}

	private static Sum sum(long count, String ours, String stripe, String difference) {
		return new Sum(count, new BigDecimal(ours), new BigDecimal(stripe), new BigDecimal(difference));
	}

}
