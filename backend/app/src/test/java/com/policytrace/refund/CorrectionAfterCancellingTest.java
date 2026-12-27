package com.policytrace.refund;

import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static com.policytrace.fake.FakeStripe.MASTERCARD;
import static com.policytrace.fake.FakeStripe.VISA;
import static com.policytrace.refund.RefundStory.JUN_15;
import static com.policytrace.refund.RefundStory.JUN_8;
import static com.policytrace.refund.RefundStory.OCT_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import com.policytrace.IntegrationTest;
import com.policytrace.fake.FakeStripe;
import com.policytrace.payment.PaymentGateway.RefundState;
import com.policytrace.web.ApiException;

/** A mistake is found after the policy was cancelled: the credits, the fee and the refund follow (SPEC 4.7). */
@IntegrationTest
class CorrectionAfterCancellingTest {

	@LocalServerPort
	int port;

	@Autowired
	ApplicationContext app;

	@Autowired
	FakeStripe stripe;

	RefundStory story;

	@BeforeEach
	void anActivePolicy() {
		story = new RefundStory(port, app);
	}

	@AfterEach
	void stripeWorksAgain() {
		stripe.reset();
	}

	/** The unused days start on the cancellation date either way, so only the charge changes. */
	@Test
	void aStartedAddOnChangesOnlyItsCharge() {
		long addOn = cancelledWithAddOnFrom(JUN_15);
		story.confirm(VISA);
		int before = story.entries();

		story.correctDate(addOn, JUN_8);

		assertThat(story.entriesAfter(before)).containsExactly("REVERSAL -1000.00", "REBILL 1035.00");
		assertThat(story.account()).as("the refund that was sent stays").isEqualTo("due 35.00, credit 0.00, in progress 0.00");
		assertThat(story.refunds()).hasSize(1);
		story.payWith(MASTERCARD);
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
	}

	/** There is no next bill, so what the customer gets back becomes a refund by itself. */
	@Test
	void aCreditOnACancelledPolicyBecomesARefund() {
		long addOn = cancelledWithAddOnFrom(JUN_8);
		story.confirm(VISA);

		story.correctDate(addOn, JUN_15);

		assertThat(story.refunds()).extracting(refund -> refund.status() + " " + refund.amount())
			.containsExactly("WAITING_FOR_CARD 35.00", "SUCCEEDED 1242.00");
		assertThat(story.confirm(VISA).get("status").stringValue()).isEqualTo("SUCCEEDED");
	}

	/**
	 * It seemed to start on day 300, after the end, so all $325.00 went back without a fee. It really started on day
	 * 265: charge $500.00, credit $460.00 for the 92 unused days, and the fee now covers both credits.
	 */
	@Test
	void anAddOnThatHadStartedAfterAllChangesItsCreditAndTheFee() {
		long addOn = cancelledWithAddOnFrom(300);
		assertThat(story.refundInWords()).isEqualTo("WAITING_FOR_CARD 1153.00 []");
		int before = story.entries();

		story.correctDate(addOn, 265);

		assertThat(story.entriesAfter(before)).containsExactly("REVERSAL -325.00", "REBILL 500.00", "REVERSAL 325.00",
				"CANCELLATION_CREDIT -460.00", "REVERSAL -92.00", "EARLY_CANCELLATION_FEE 138.00");
		// 3,650.00 + 325.00 paid, 920.00 + 460.00 back, 138.00 fee, 175.00 more for the add-on
		assertThat(story.refunds()).extracting(refund -> refund.status() + " " + refund.amount())
			.containsExactly("WAITING_FOR_CARD 1067.00", "CLOSED 1153.00");
		assertThat(story.refundEvents()).containsExactly("REFUND_REQUESTED BROKER", "REFUND_CLOSED BROKER",
				"REFUND_REQUESTED BROKER");
		assertThat(story.confirm(VISA).get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
	}

	@Test
	void correctingTwiceAlwaysReplacesTheLatest() {
		long addOn = cancelledWithAddOnFrom(300);
		story.correctDate(addOn, 265);
		int before = story.entries();

		story.correctDate(addOn, 264);

		assertThat(story.entriesAfter(before)).as("credit and fee stay the same")
			.containsExactly("REVERSAL -500.00", "REBILL 505.00");
		assertThat(story.refundInWords()).isEqualTo("WAITING_FOR_CARD 1062.00 []");
	}

	@Test
	void theMainPriceChangesItsCreditAndTheFeeButNotTheOtherCredit() {
		cancelledWithAddOnFrom(JUN_15);
		story.confirm(VISA);
		int before = story.entries();

		story.correctMainPrice("7300.00");

		assertThat(story.entriesAfter(before)).containsExactly("REVERSAL -3650.00", "REBILL 7300.00", "REVERSAL 920.00",
				"CANCELLATION_CREDIT -1840.00", "REVERSAL -138.00", "EARLY_CANCELLATION_FEE 230.00");
		assertThat(story.account()).as("3650.00 - 920.00 + 92.00")
			.isEqualTo("due 2822.00, credit 0.00, in progress 0.00");
	}

	@Test
	void whileMoneyIsBeingSentNothingIsCorrected() {
		long addOn = cancelledWithAddOnFrom(JUN_15);
		stripe.refundsGo(part -> RefundState.Status.PROCESSING);
		story.confirm(VISA);
		int before = story.entries();

		assertThatExceptionOfType(ApiException.class).isThrownBy(() -> story.correctDate(addOn, JUN_8))
			.withMessage(RefundTest.BEING_SENT);

		assertThat(story.entries()).isEqualTo(before);
	}

	/** No money moved, so everything is asked for again in one new refund. */
	@Test
	void aFailedRefundIsReplacedByOneWithTheRightAmount() {
		long addOn = cancelledWithAddOnFrom(JUN_15);
		stripe.refundsGo(part -> RefundState.Status.FAILED);
		story.confirm(VISA);
		long failed = story.refund().id();
		stripe.reset();

		story.correctDate(addOn, JUN_8);

		assertThat(story.refunds()).extracting(refund -> refund.status() + " " + refund.amount())
			.containsExactly("WAITING_FOR_CARD 1207.00", "FAILED 1242.00");
		assertThat(story.customer.post("/api/refunds/" + failed + "/retry", null, key()).statusCode()).isEqualTo(409);
		ok(story.confirm(story.customer, "{\"cardId\":\"" + story.cardId(VISA) + "\"}", key()));
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
	}

	/** Paid with two cards, cancelled by the customer on day 273. @return the add-on */
	private long cancelledWithAddOnFrom(int day) {
		long addOn = story.addHiredAuto(day);
		story.payWith(MASTERCARD);
		story.cancel(OCT_1, "CUSTOMER");
		return addOn;
	}

}
