package com.policytrace.cancellation;

import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static com.policytrace.fake.FakeStripe.MASTERCARD;
import static com.policytrace.fake.FakeStripe.VISA;
import static com.policytrace.refund.RefundStory.JUN_15;
import static com.policytrace.refund.RefundStory.JUN_8;
import static com.policytrace.refund.RefundStory.OCT_1;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import com.policytrace.InJuly2026;
import com.policytrace.Story;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.refund.RefundStory;
import com.policytrace.signing.SigningGateway.State;

/** Cancelling through the API, up to the money at the fake Stripe (SPEC 4.6). */
@InJuly2026
class CancelPolicyTest {

	@LocalServerPort
	int port;

	@Autowired
	ApplicationContext app;

	@Autowired
	FakeStripe stripe;

	@Autowired
	FakeDocusign docusign;

	RefundStory story;

	@BeforeEach
	void anActivePolicy() {
		story = new RefundStory(port, app);
	}

	@AfterEach
	void servicesWorkAgain() {
		stripe.reset();
		docusign.reset();
	}

	@Test
	void referenceCaseWhenTheInsurerCancels() {
		story.addHiredAuto(JUN_15);
		story.payWith(MASTERCARD);

		assertThat(story.preview(OCT_1, "INSURER").toString()).isEqualTo("""
				{"cancelledOn":"%s","cancelledBy":"INSURER","credits":[\
				{"coverageName":"General liability","amount":"-920.00","formula":"$3,650.00 x 92 / 365 days = $920.00"},\
				{"coverageName":"Hired and non-owned auto","amount":"-460.00","formula":"$1,825.00 x 92 / 365 days = $460.00"}],\
				"fee":null,"unpaid":"0.00","result":"REFUND","amount":"1380.00"}""".formatted(RefundStory.day(OCT_1)));
		assertThat(story.status()).as("a preview changes nothing").isEqualTo("ACTIVE");

		JsonNode page = story.cancel(OCT_1, "INSURER");

		assertThat(page.get("status").stringValue()).isEqualTo("CANCELLED");
		assertThat(story.entriesAfter(2)).containsExactly("CANCELLATION_CREDIT -920.00", "CANCELLATION_CREDIT -460.00");
		assertThat(story.refundInWords()).isEqualTo("WAITING_FOR_CARD 1380.00 []");
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress -1380.00");
		assertSentBack(VISA, "1380.00");
	}

	@Test
	void referenceCaseWhenTheCustomerAsks() {
		story.addHiredAuto(JUN_15);
		story.payWith(MASTERCARD);

		JsonNode preview = story.preview(OCT_1, "CUSTOMER");
		assertThat(preview.get("fee").toString())
			.isEqualTo("{\"amount\":\"138.00\",\"formula\":\"10% x $1,380.00 = $138.00\"}");
		assertThat(preview.get("amount").stringValue()).isEqualTo("1242.00");

		story.cancel(OCT_1, "CUSTOMER");

		assertThat(story.entriesAfter(2)).containsExactly("CANCELLATION_CREDIT -920.00", "CANCELLATION_CREDIT -460.00",
				"EARLY_CANCELLATION_FEE 138.00");
		assertSentBack(VISA, "1242.00");
		assertThat(story.refundEvents()).containsExactly("REFUND_REQUESTED BROKER", "REFUND_CONFIRMED POLICYHOLDER",
				"REFUND_SUCCEEDED service:stripe");
	}

	/** The debrief scenario, not paid, and then cancelled. */
	@Test
	void whatIsNotPaidYetIsTakenOffTheRefund() {
		story.addHiredAuto(JUN_15);
		story.payWith(MASTERCARD);
		story.correctDate(JUN_8);
		assertThat(story.account()).isEqualTo("due 35.00, credit 0.00, in progress 0.00");

		JsonNode preview = story.preview(OCT_1, "INSURER");
		assertThat(preview.get("unpaid").stringValue()).isEqualTo("35.00");
		assertThat(preview.get("amount").stringValue()).isEqualTo("1345.00");

		story.cancel(OCT_1, "INSURER");

		assertSentBack(VISA, "1345.00");
	}

	@ParameterizedTest
	@ValueSource(strings = { "INSURER", "CUSTOMER" })
	void onTheStartDateEverythingGoesBackWithoutAFee(String by) {
		JsonNode preview = story.preview(0, by);
		assertThat(preview.get("fee").isNull()).isTrue();

		story.cancel(0, by);

		assertSentBack(VISA, "3650.00");
	}

	@Test
	void onTheEndDateNothingGoesBack() {
		JsonNode preview = story.preview(365, "CUSTOMER");
		assertThat(preview.get("credits")).isEmpty();
		assertThat(preview.get("fee").isNull()).isTrue();
		assertThat(preview.get("result").stringValue() + " " + preview.get("amount").stringValue())
			.isEqualTo("NOTHING 0.00");

		JsonNode page = story.cancel(365, "CUSTOMER");

		assertThat(page.get("status").stringValue()).isEqualTo("CANCELLED");
		assertThat(story.refunds()).isEmpty();
		assertThat(story.entries()).isEqualTo(1);
	}

	/** The add-on would start on day 300. All of it goes back, and the fee is only on the main cover. */
	@Test
	void anAddOnThatHasNotStartedGoesBackWithoutAFee() {
		story.addHiredAuto(300);
		story.payWith(MASTERCARD);

		JsonNode preview = story.preview(OCT_1, "CUSTOMER");

		assertThat(preview.get("credits").get(1).toString())
			.isEqualTo("{\"coverageName\":\"Hired and non-owned auto\",\"amount\":\"-325.00\","
					+ "\"formula\":\"$1,825.00 x 65 / 365 days = $325.00\"}");
		assertThat(preview.get("fee").get("formula").stringValue()).isEqualTo("10% x $920.00 = $92.00");
		story.cancel(OCT_1, "CUSTOMER");
		assertSentBack(VISA, "1153.00");
	}

	/** Close to the end, the unpaid add-on is more than what goes back. */
	@Test
	void whatIsStillOwedCanBePaidAfterCancelling() {
		story.addHiredAuto(JUN_15);

		assertThat(story.preview(363, "INSURER").get("result").stringValue()).isEqualTo("DUE");
		JsonNode page = story.cancel(363, "INSURER");

		// 1000.00 - 2 days of 10.00 and 5.00
		assertThat(page.get("account").get("amountDue").stringValue()).isEqualTo("970.00");
		assertThat(story.refunds()).isEmpty();
		story.payWith(MASTERCARD);
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
		assertThat(story.status()).isEqualTo("CANCELLED");
	}

	/** A credit that waits for a card is part of what goes back, once. */
	@Test
	void aRefundThatWaitsForACardIsReplaced() {
		story.addHiredAuto(JUN_8);
		story.payWith(MASTERCARD);
		story.correctDate(JUN_15);
		ok(story.approveCredit());
		assertThat(story.refundInWords()).isEqualTo("WAITING_FOR_CARD 35.00 []");
		assertThat(story.preview(OCT_1, "INSURER").get("unpaid").stringValue()).isEqualTo("-35.00");

		story.cancel(OCT_1, "INSURER");

		assertThat(story.refunds()).extracting(refund -> refund.status() + " " + refund.amount())
			.containsExactly("WAITING_FOR_CARD 1415.00", "CLOSED 35.00");
		assertSentBack(VISA, "1415.00");
	}

	@Test
	void anUnsignedAddOnIsWithdrawnAndCostsNothing() {
		String envelope = anUnsignedAddOn();

		JsonNode page = story.cancel(OCT_1, "INSURER");

		assertThat(page.get("coverages")).extracting(coverage -> coverage.get("status").stringValue())
			.containsExactly("CONFIRMED", "WITHDRAWN");
		assertThat(page.get("documents")).extracting(document -> document.get("type").stringValue() + " "
				+ document.path("signature").path("status").stringValue("none"))
			.containsExactly("CANCELLATION none", "ENDORSEMENT CLOSED", "POLICY SIGNED");
		assertThat(docusign.envelope(envelope).state().status()).isEqualTo(State.Status.CANCELLED);
		assertThat(story.refund().amount()).isEqualTo(new BigDecimal("920.00"));
	}

	@Test
	void theCancellationCountsEvenIfDocusignIsDown() {
		anUnsignedAddOn();
		docusign.setDown(true);

		assertThat(story.cancel(OCT_1, "INSURER").get("status").stringValue()).isEqualTo("CANCELLED");
	}

	@Test
	void theDocumentShowsTheSameNumbersAndEscapesTheReason() {
		String body = "{\"cancelledOn\":\"" + RefundStory.day(OCT_1) + "\",\"cancelledBy\":\"CUSTOMER\",\"version\":"
				+ story.version() + ",\"reason\":\"<b>Moved</b>\"}";
		ok(story.broker.post("/api/policies/" + story.policyId + "/cancellation", body, key()));

		JsonNode document = ok(story.customer.get("/api/policies/" + story.policyId + "/documents")).get(0);

		assertThat(document.get("title").stringValue()).startsWith("Cancellation of policy GL-");
		assertThat(document.get("content").stringValue()).contains("$3,650.00 x 92 / 365 days = $920.00",
				"10% x $920.00 = $92.00", "We send back</td><td class=\"amount\">$828.00", "&lt;b&gt;Moved&lt;/b&gt;")
			.doesNotContain("<b>Moved");
	}

	@Test
	void anOpenPaymentPageIsClosedFirst() {
		story.addHiredAuto(JUN_15);
		long payment = story.pressPay();
		assertThat(story.preview(OCT_1, "INSURER").get("unpaid").stringValue()).as("also while a page is open")
			.isEqualTo("1000.00");

		JsonNode page = story.cancel(OCT_1, "INSURER");

		assertThat(story.payment(payment).get("status").stringValue()).isEqualTo("CLOSED");
		assertThat(page.get("account").get("amountDue").stringValue()).as("1000.00 - 920.00 - 460.00").isEqualTo("0.00");
		assertThat(story.refundInWords()).isEqualTo("WAITING_FOR_CARD 380.00 []");
	}

	@Test
	void aCustomerWhoJustPaidGetsMoreBack() {
		story.addHiredAuto(JUN_15);
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), MASTERCARD);

		story.cancel(OCT_1, "INSURER");

		assertThat(story.payment(payment).get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(story.refundInWords()).isEqualTo("WAITING_FOR_CARD 1380.00 []");
	}

	@Test
	void whenStripeIsDownNothingChanges() {
		story.addHiredAuto(JUN_15);
		story.pressPay();
		JsonNode before = story.page();
		stripe.setDown(true);

		error(story.tryToCancel(story.broker, OCT_1, "INSURER", story.version(), key()), 502, "STRIPE_UNAVAILABLE");

		assertThat(story.page()).isEqualTo(before);
	}

	@Test
	void whatCannotBeCancelledIsRefused() {
		long version = story.version();
		assertThat(error(story.tryToCancel(story.broker, OCT_1, "INSURER", version - 1, key()), 409, "POLICY_CHANGED"))
			.contains("Please reload");
		error(story.tryToCancel(story.broker, -1, "INSURER", version, key()), 400, "VALIDATION_FAILED");
		error(story.tryToCancel(story.broker, 366, "INSURER", version, key()), 400, "VALIDATION_FAILED");
		error(story.tryToCancel(story.broker, OCT_1, "NOBODY", version, key()), 400, "VALIDATION_FAILED");
		error(story.tryToCancel(story.broker, OCT_1, "INSURER", version), 400, "IDEMPOTENCY_KEY_MISSING");
		error(story.broker.post("/api/policies/" + story.policyId + "/cancellation", "{}", key()), 400,
				"VALIDATION_FAILED");
		error(story.broker.post("/api/policies/" + story.policyId + "/cancellation/preview", "{}"), 400,
				"VALIDATION_FAILED");
		assertThat(story.status()).isEqualTo("ACTIVE");

		story.cancel(OCT_1, "INSURER");
		assertThat(error(story.tryToCancel(story.broker, OCT_1, "INSURER", story.version(), key()), 409,
				"NOT_POSSIBLE_NOW")).isEqualTo("This policy is already cancelled.");
		assertThat(story.refunds()).hasSize(1);
	}

	@Test
	void onlyAnActivePolicyCanBeCancelled() {
		story.issued2026();

		error(story.tryToCancel(story.broker, OCT_1, "INSURER", 0, key()), 409, "NOT_POSSIBLE_NOW");
	}

	@Test
	void theSameRequestTwiceIsOneCancellation() {
		long version = story.version();
		String[] key = Story.key();

		JsonNode first = ok(story.tryToCancel(story.broker, OCT_1, "INSURER", version, key));

		assertThat(ok(story.tryToCancel(story.broker, OCT_1, "INSURER", version, key))).isEqualTo(first);
		assertThat(story.refunds()).hasSize(1);
		assertThat(story.entries()).isEqualTo(2);
	}

	/** Opened at DocuSign, but not signed. @return the envelope */
	private String anUnsignedAddOn() {
		created(story.add(story.version(), RefundStory.LIQUOR, "2026-06-15"));
		story.documentId = story.coverage(RefundStory.LIQUOR).get("documentId").longValue();
		return story.envelope();
	}

	/** The customer chooses the card, and the money is really there. */
	private void assertSentBack(String card, String amount) {
		JsonNode refund = story.confirm(card);

		assertThat(refund.get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(refund.get("amount").stringValue()).isEqualTo(amount);
		assertThat(story.refundInWords()).isEqualTo("SUCCEEDED " + amount + " [" + card + " SUCCEEDED " + amount + "]");
		BigDecimal atStripe = BigDecimal.ZERO;
		for (JsonNode payment : story.page().get("payments")) {
			atStripe = atStripe.add(stripe.refunded(payment.get("id").longValue()));
		}
		assertThat(atStripe).isEqualTo(new BigDecimal(amount));
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
	}

}
