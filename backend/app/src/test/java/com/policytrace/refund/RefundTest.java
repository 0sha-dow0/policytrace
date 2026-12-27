package com.policytrace.refund;

import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static com.policytrace.fake.FakeStripe.MASTERCARD;
import static com.policytrace.fake.FakeStripe.VISA;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.FAILED;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.PROCESSING;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.SUCCEEDED;
import static com.policytrace.refund.RefundStory.JUN_15;
import static com.policytrace.refund.RefundStory.JUN_8;
import static com.policytrace.refund.RefundStory.OCT_1;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.InJuly2026;
import com.policytrace.fake.FakeStripe;
import com.policytrace.fake.FakeStripe.SignedMessage;
import com.policytrace.payment.PaymentGateway.RefundState;

/** Sending money back, one step after the other (SPEC 4.8). RefundConcurrencyTest has the same at the same moment. */
@InJuly2026
class RefundTest {

	static final String BEING_SENT = "A refund is being sent right now. Please try again when it has finished.";

	@LocalServerPort
	int port;

	@Autowired
	ApplicationContext app;

	@Autowired
	FakeStripe stripe;

	@Autowired
	JdbcClient jdbc;

	RefundStory story;

	/** The payment of the main cover, $3,650.00 with Visa. */
	long visa;

	@BeforeEach
	void anActivePolicy() {
		story = new RefundStory(port, app);
		visa = story.page().get("payments").get(0).get("id").longValue();
	}

	@AfterEach
	void stripeWorksAgain() {
		stripe.reset();
	}

	// The credit of an active policy

	@Test
	void theBrokerRefundsTheWholeOpenCredit() {
		aCreditOf35();

		JsonNode page = ok(story.approveCredit());

		assertThat(page.get("status").stringValue()).isEqualTo("ACTIVE");
		assertThat(page.get("openLines")).isEmpty();
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress -35.00");
		assertThat(story.confirm(VISA).get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(stripe.refunded(visa)).isEqualTo(new BigDecimal("35.00"));
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
		assertThat(story.refundEvents()).containsExactly("CREDIT_REFUND_APPROVED BROKER", "REFUND_REQUESTED BROKER",
				"REFUND_CONFIRMED POLICYHOLDER", "REFUND_SUCCEEDED service:stripe");
	}

	@Test
	void withoutAnOpenCreditThereIsNothingToApprove() {
		assertThat(error(story.approveCredit(), 409, "NOT_POSSIBLE_NOW")).isEqualTo("There is no open credit to refund.");

		aCreditOf35();
		ok(story.approveCredit());
		assertThat(error(story.approveCredit(), 409, "NOT_POSSIBLE_NOW")).as("already reserved")
			.isEqualTo("There is no open credit to refund.");
		assertThat(story.refunds()).hasSize(1);

		error(story.broker.post("/api/policies/" + story.policyId + "/credit-refund", "{\"version\":0}", key()), 409,
				"POLICY_CHANGED");
		error(story.broker.post("/api/policies/" + story.policyId + "/credit-refund", "{}", key()), 400,
				"VALIDATION_FAILED");
	}

	// Which card

	@Test
	void withOneCardThereIsOneChoice() {
		story.cancel(OCT_1, "INSURER");

		assertThat(story.cards().toString()).isEqualTo("""
				{"refundId":%d,"amount":"920.00","cards":[{"cardId":"%d","brand":"visa","last4":"4242",\
				"canTake":"3650.00","possible":true,"reason":null}],"split":null}""".formatted(story.refund().id(), visa));
	}

	@Test
	void aCardThatCannotTakeItAllSaysWhy() {
		story.addHiredAuto(JUN_15);
		long mastercard = story.payWith(MASTERCARD);
		story.cancel(OCT_1, "INSURER");

		assertThat(story.cards().get("cards").get(1).toString()).isEqualTo("""
				{"cardId":"%d","brand":"mastercard","last4":"4444","canTake":"1000.00","possible":false,\
				"reason":"At most $1,000.00 can go back to this card, because that is what you paid with it."}"""
			.formatted(mastercard));
		assertThat(story.cards().get("split").isNull()).isTrue();
		error(story.confirm(story.customer, "{\"cardId\":\"" + mastercard + "\"}", key()), 400, "VALIDATION_FAILED");
		error(story.confirm(story.customer, "{\"split\":true}", key()), 400, "VALIDATION_FAILED");
		assertThat(story.refundInWords()).isEqualTo("WAITING_FOR_CARD 1380.00 []");
	}

	@Test
	void theCustomerCanChooseTheSecondCard() {
		story.addHiredAuto(JUN_15);
		long mastercard = story.payWith(MASTERCARD);
		story.cancel(300, "INSURER");

		assertThat(story.confirm(MASTERCARD).get("parts").toString()).isEqualTo("[{\"cardBrand\":\"mastercard\","
				+ "\"cardLast4\":\"4444\",\"amount\":\"975.00\",\"status\":\"SUCCEEDED\",\"reason\":null}]");
		assertThat(stripe.refunded(mastercard)).isEqualTo(new BigDecimal("975.00"));
		assertThat(stripe.refunded(visa)).isZero();
	}

	@Test
	void oneCardWithTwoPaymentsTakesFromTheOldestFirst() {
		story.addHiredAuto(JUN_15);
		long second = story.payWith(VISA);
		story.cancel(0, "INSURER");
		assertThat(story.cards().get("cards")).hasSize(1);

		JsonNode refund = story.confirm(VISA);

		assertThat(refund.get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(story.refundInWords())
			.isEqualTo("SUCCEEDED 4650.00 [4242 SUCCEEDED 3650.00, 4242 SUCCEEDED 1000.00]");
		assertThat(stripe.refunded(visa)).isEqualTo(new BigDecimal("3650.00"));
		assertThat(stripe.refunded(second)).isEqualTo(new BigDecimal("1000.00"));
	}

	/** What went back before is no longer there. */
	@Test
	void anEarlierRefundLeavesLessForTheNextOne() {
		aCreditOf35();
		ok(story.approveCredit());
		story.confirm(VISA);

		story.cancel(0, "INSURER");

		assertThat(story.cards().get("cards")).extracting(card -> card.get("canTake").stringValue())
			.containsExactly("3615.00", "1035.00");
		assertThat(story.cards().get("cards")).extracting(card -> card.get("reason").stringValue())
			.containsExactly(
					"At most $3,615.00 can go back to this card, because that is what is left of what you paid with it.",
					"At most $1,035.00 can go back to this card, because that is what you paid with it.");
	}

	@Test
	void aSplitIsShownAndThenSent() {
		long mastercard = aRefundNoCardCanTakeAlone();

		JsonNode cards = story.cards();
		assertThat(cards.get("cards")).noneMatch(card -> card.get("possible").booleanValue());
		assertThat(cards.get("split").toString()).isEqualTo("""
				[{"cardId":"%d","brand":"visa","last4":"4242","amount":"3650.00"},\
				{"cardId":"%d","brand":"mastercard","last4":"4444","amount":"1000.00"}]""".formatted(visa, mastercard));

		assertThat(story.confirmSplit().get("status").stringValue()).isEqualTo("SUCCEEDED");

		assertThat(stripe.refunded(visa)).isEqualTo(new BigDecimal("3650.00"));
		assertThat(stripe.refunded(mastercard)).isEqualTo(new BigDecimal("1000.00"));
	}

	@Test
	void aWrongChoiceIsRefused() {
		story.cancel(OCT_1, "INSURER");

		for (String body : new String[] { "{}", "{\"split\":false}", "{\"cardId\":\"0\"}",
				"{\"cardId\":\"fingerprint-4242\"}", "{\"cardId\":\"" + visa + "\",\"split\":true}" }) {
			error(story.confirm(story.customer, body, key()), 400, "VALIDATION_FAILED");
		}
		error(story.confirm(story.customer, "{\"cardId\":\"" + visa + "\"}"), 400, "IDEMPOTENCY_KEY_MISSING");
		error(story.retry(story.customer, key()), 409, "NOT_POSSIBLE_NOW");

		story.confirm(VISA);
		error(story.confirm(story.customer, "{\"cardId\":\"" + visa + "\"}", key()), 409, "NOT_POSSIBLE_NOW");
		error(story.customer.get("/api/refunds/" + story.refund().id() + "/cards"), 409, "NOT_POSSIBLE_NOW");
		assertThat(stripe.refundsOf(visa)).hasSize(1);
	}

	@Test
	void theSameConfirmationTwiceSendsTheMoneyOnce() {
		story.cancel(OCT_1, "INSURER");
		String body = "{\"cardId\":\"" + visa + "\"}";
		String[] key = key();

		JsonNode first = ok(story.confirm(story.customer, body, key));

		assertThat(ok(story.confirm(story.customer, body, key))).isEqualTo(first);
		assertThat(stripe.refundsOf(visa)).hasSize(1);
	}

	// Parts that fail

	@Test
	void onlyTheFailedPartIsSentAgain() {
		long mastercard = aRefundNoCardCanTakeAlone();
		stripe.refundsGo(part -> part.paymentIntentId().endsWith("_" + mastercard) ? FAILED : SUCCEEDED);

		JsonNode refund = story.confirmSplit();

		assertThat(refund.get("status").stringValue()).as("some money moved").isEqualTo("PROCESSING");
		assertThat(refund.get("completedAt").isNull()).isTrue();
		assertThat(refund.get("parts").get(1).get("reason").stringValue())
			.isEqualTo("The card has expired or was canceled.");
		assertThat(story.refundInWords())
			.isEqualTo("PROCESSING 4650.00 [4242 SUCCEEDED 3650.00, 4444 FAILED 1000.00]");
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress -4650.00");

		stripe.reset();
		assertThat(ok(story.retry(story.broker, key())).get("status").stringValue()).isEqualTo("SUCCEEDED");

		assertThat(stripe.refundsOf(visa)).hasSize(1);
		assertThat(stripe.refundsOf(mastercard)).as("a new refund, not the failed one again").hasSize(2);
		assertThat(jdbc.sql("""
				select details ->> 'stripeRefund' from policy_events where policy_id = ? and type = 'REFUND_FAILED'
				""").param(story.policyId).query(String.class).list()).as("the id of the failed one is kept")
			.containsExactly(stripe.refundsOf(mastercard).getFirst());
		assertThat(stripe.refunded(mastercard)).isEqualTo(new BigDecimal("1000.00"));
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
		error(story.retry(story.broker, key()), 409, "NOT_POSSIBLE_NOW");
	}

	@Test
	void whenEveryPartFailsNoMoneyMovedAndTheCreditIsOpenAgain() {
		aRefundNoCardCanTakeAlone();
		stripe.refundsGo(part -> FAILED);

		assertThat(story.confirmSplit().get("status").stringValue()).isEqualTo("FAILED");

		assertThat(story.account()).isEqualTo("due 0.00, credit 4650.00, in progress 0.00");
		assertThat(story.refundEvents()).endsWith("REFUND_FAILED service:stripe", "REFUND_FAILED service:stripe");

		stripe.reset();
		assertThat(ok(story.retry(story.customer, key())).get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
	}

	/** The first card no longer works at all. Without a new request, the customer's money would be stuck. */
	@Test
	void afterAFailedRefundOnACancelledPolicyTheCustomerCanChooseAnotherCard() {
		story.addHiredAuto(JUN_15);
		long mastercard = story.payWith(MASTERCARD);
		story.cancel(300, "INSURER");
		assertThat(error(story.approveCredit(), 409, "NOT_POSSIBLE_NOW")).as("the refund still waits for a card")
			.isEqualTo("There is no open credit to refund.");
		stripe.refundsGo(part -> FAILED);
		story.confirm(VISA);
		assertThat(story.account()).isEqualTo("due 0.00, credit 975.00, in progress 0.00");
		stripe.reset();

		JsonNode page = ok(story.approveCredit());

		assertThat(page.get("status").stringValue()).isEqualTo("CANCELLED");
		assertThat(page.get("refunds")).extracting(refund -> refund.get("status").stringValue() + " "
				+ refund.get("amount").stringValue()).containsExactly("WAITING_FOR_CARD 975.00", "FAILED 975.00");
		assertThat(story.confirm(MASTERCARD).get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(stripe.refunded(mastercard)).isEqualTo(new BigDecimal("975.00"));
		assertThat(stripe.refunded(visa)).isZero();
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
	}

	@Test
	void aFailedRefundCannotBeSentAgainAfterTheAmountChanged() {
		aCreditOf35();
		ok(story.approveCredit());
		stripe.refundsGo(part -> FAILED);
		story.confirm(VISA);
		story.correctDate(JUN_15 - 1);

		assertThat(error(story.retry(story.customer, key()), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("The amount changed since this refund failed, so it cannot be sent again.");

		stripe.reset();
		ok(story.approveCredit());
		assertThat(story.refund().amount()).isEqualTo(new BigDecimal("30.00"));
	}

	// Changes to the policy

	@Test
	void aNewChargeReplacesARequestThatWaitsForACard() {
		aCreditOf35();
		ok(story.approveCredit());
		long replaced = story.refund().id();

		story.correctDate(JUN_15 - 1);

		assertThat(story.refunds()).extracting(refund -> refund.status() + " " + refund.amount())
			.containsExactly("WAITING_FOR_CARD 30.00", "CLOSED 35.00");
		assertThat(story.refundEvents()).endsWith("REFUND_CLOSED BROKER", "REFUND_REQUESTED BROKER");
		assertThat(error(story.customer.post("/api/refunds/" + replaced + "/confirm",
				"{\"cardId\":\"" + visa + "\"}", key()), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("The amount changed, so this refund was replaced. Please go back.");
	}

	/** Liquor liability: $1,200.00 x 200 / 365 = $657.53, minus the credit of $35.00. */
	@Test
	void aNewChargeThatIsMoreThanTheCreditLeavesNoRefund() {
		aCreditOf35();
		ok(story.approveCredit());

		story.added(RefundStory.LIQUOR, RefundStory.day(JUN_15));

		assertThat(story.refunds()).extracting(RefundViews.View::status).containsExactly(RefundStatus.CLOSED);
		assertThat(story.account()).isEqualTo("due 622.53, credit 0.00, in progress 0.00");
		assertThat(story.refundEvents()).as("the customer signed the new coverage").endsWith("REFUND_CLOSED POLICYHOLDER");
	}

	/** On an active policy, only the broker turns a credit into a refund. */
	@Test
	void withoutARequestACreditStaysACredit() {
		aCreditOf35();

		assertThat(story.refunds()).isEmpty();
		assertThat(story.account()).isEqualTo("due 0.00, credit 35.00, in progress 0.00");
	}

	@Test
	void nothingChangesWhileMoneyIsBeingSent() {
		aCreditOf35();
		ok(story.approveCredit());
		stripe.refundsGo(part -> PROCESSING);
		story.confirm(VISA);
		JsonNode before = story.page();

		assertThat(error(story.tryToCorrectDate(JUN_8), 409, "NOT_POSSIBLE_NOW")).isEqualTo(BEING_SENT);
		assertThat(error(story.tryToCancel(story.broker, OCT_1, "INSURER", story.version(), key()), 409,
				"NOT_POSSIBLE_NOW")).isEqualTo(BEING_SENT);
		assertThat(error(story.approveCredit(), 409, "NOT_POSSIBLE_NOW")).isEqualTo(BEING_SENT);

		assertThat(story.page()).isEqualTo(before);
		stripe.refundGoes(stripe.refundsOf(visa).getFirst(), SUCCEEDED);
		story.openRefund();
		story.correctDate(JUN_8);
	}

	// Messages and answers in any order

	@Test
	void aPendingRefundIsFinishedByTheMessage() {
		String atStripe = aPendingRefund();
		SignedMessage message = stripe.refundChanged(atStripe);
		assertThat(story.send(message).statusCode()).isEqualTo(200);
		assertThat(story.refund().status()).as("nothing new yet").isEqualTo(RefundStatus.PROCESSING);

		stripe.refundGoes(atStripe, SUCCEEDED);
		assertThat(story.send(message).statusCode()).isEqualTo(200);
		assertThat(story.refund().status()).as("the same message counts once").isEqualTo(RefundStatus.PROCESSING);
		SignedMessage next = stripe.refundChanged(atStripe);
		for (int i = 0; i < 3; i++) {
			assertThat(story.send(next).statusCode()).isEqualTo(200);
		}

		assertThat(story.refund().status()).isEqualTo(RefundStatus.SUCCEEDED);
		assertThat(story.refundEvents()).filteredOn("REFUND_SUCCEEDED service:stripe"::equals).hasSize(1);
	}

	@Test
	void openingAPendingRefundAsksStripe() {
		String atStripe = aPendingRefund();
		assertThat(story.openRefund().get("status").stringValue()).isEqualTo("PROCESSING");

		stripe.refundGoes(atStripe, SUCCEEDED);

		assertThat(story.openRefund().get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(stripe.refundsOf(visa)).hasSize(1);
	}

	/** Banks can return money days after Stripe called the refund a success. */
	@Test
	void aRefundThatFailsLaterOpensTheCreditAgain() {
		story.cancel(OCT_1, "INSURER");
		story.confirm(VISA);
		String atStripe = stripe.refundsOf(visa).getFirst();
		stripe.refundGoes(atStripe, FAILED);

		assertThat(story.send(stripe.refundChanged(atStripe)).statusCode()).isEqualTo(200);

		assertThat(story.refundInWords()).isEqualTo("FAILED 920.00 [4242 FAILED 920.00]");
		assertThat(story.account()).isEqualTo("due 0.00, credit 920.00, in progress 0.00");
		assertThat(ok(story.retry(story.customer, key())).get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(stripe.refunded(visa)).isEqualTo(new BigDecimal("920.00"));
	}

	/** The credit of the late failure is open beside a request that waits. One new request takes both. */
	@Test
	void aRefundThatFailsLateBesideAWaitingOne() {
		aCreditOf35();
		ok(story.approveCredit());
		story.confirm(VISA);
		long failedLate = story.refund().id();
		story.correctDate(JUN_15 + 1);
		ok(story.approveCredit());
		String atStripe = stripe.refundsOf(visa).getFirst();
		stripe.refundGoes(atStripe, FAILED);
		assertThat(story.send(stripe.refundChanged(atStripe)).statusCode()).isEqualTo(200);
		assertThat(story.account()).isEqualTo("due 0.00, credit 35.00, in progress -5.00");

		error(story.customer.post("/api/refunds/" + failedLate + "/retry", null, key()), 409, "NOT_POSSIBLE_NOW");
		ok(story.approveCredit());

		assertThat(story.refunds()).extracting(refund -> refund.status() + " " + refund.amount())
			.containsExactly("WAITING_FOR_CARD 40.00", "CLOSED 5.00", "FAILED 35.00");
	}

	/** The failure arrives while we still wait for the answer "succeeded" to our own request. */
	@Test
	void aMessageThatOvertakesOurAnswerWins() {
		story.cancel(OCT_1, "INSURER");
		stripe.beforeAnswer(action -> {
			if (action.equals("refund")) {
				String atStripe = stripe.refundsOf(visa).getFirst();
				stripe.refundGoes(atStripe, FAILED);
				assertThat(story.send(stripe.refundChanged(atStripe)).statusCode()).isEqualTo(200);
			}
		});

		assertThat(story.confirm(VISA).get("status").stringValue()).isEqualTo("FAILED");
	}

	@Test
	void aMessageAboutAnEarlierAttemptChangesNothing() {
		story.cancel(OCT_1, "INSURER");
		stripe.refundsGo(part -> FAILED);
		story.confirm(VISA);
		stripe.refundsGo(part -> PROCESSING);
		ok(story.retry(story.customer, key()));
		SignedMessage old = stripe.refundChanged(stripe.refundsOf(visa).getFirst());

		assertThat(story.send(old).statusCode()).isEqualTo(200);

		assertThat(story.refundInWords()).isEqualTo("PROCESSING 920.00 [4242 PROCESSING 920.00]");
		assertThat(jdbc.sql("select result from integration_events where external_id = ?")
			.param(RefundStory.JSON.readTree(old.body()).get("id").stringValue())
			.query(String.class)
			.single()).isEqualTo("IGNORED");
	}

	// Stops and outages

	/** The parts are saved, but Stripe never heard of them. */
	@Test
	void whenStripeDoesNotAnswerTheRefundIsSentLater() {
		story.cancel(OCT_1, "INSURER");
		String body = "{\"cardId\":\"" + visa + "\"}";
		String[] key = key();
		stripe.setDown(true);

		assertThat(ok(story.confirm(story.customer, body, key)).get("status").stringValue()).isEqualTo("PROCESSING");
		error(story.customer.get("/api/refunds/" + story.refund().id()), 502, "STRIPE_UNAVAILABLE");
		assertThat(stripe.refundsOf(visa)).isEmpty();
		stripe.reset();

		assertThat(ok(story.confirm(story.customer, body, key)).get("status").stringValue())
			.as("pressing the button again")
			.isEqualTo("SUCCEEDED");
		assertThat(stripe.refundsOf(visa)).hasSize(1);
	}

	/** Stripe sent the money, but we stopped before saving that. */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aStopAfterStripeSentTheMoneyLosesNothing(boolean byMessage) {
		long mastercard = aRefundNoCardCanTakeAlone();
		stripe.beforeAnswer(action -> {
			throw new IllegalStateException("The server stopped");
		});
		error(story.confirm(story.customer, "{\"split\":true}", key()), 500, "INTERNAL_ERROR");
		stripe.reset();
		assertThat(story.refundInWords())
			.isEqualTo("PROCESSING 4650.00 [4242 PROCESSING 3650.00, 4444 PROCESSING 1000.00]");
		assertThat(stripe.refundsOf(mastercard)).isEmpty();

		if (byMessage) {
			story.send(stripe.refundChanged(stripe.refundsOf(visa).getFirst()));
			assertThat(story.refundInWords())
				.isEqualTo("PROCESSING 4650.00 [4242 SUCCEEDED 3650.00, 4444 PROCESSING 1000.00]");
		}
		assertThat(story.openRefund().get("status").stringValue()).isEqualTo("SUCCEEDED");

		assertThat(stripe.refundsOf(visa)).hasSize(1);
		assertThat(stripe.refundsOf(mastercard)).hasSize(1);
	}

	@ParameterizedTest
	@EnumSource(RefundState.Status.class)
	void theStatusOfOnePartIsTheStatusOfTheRefund(RefundState.Status result) {
		story.cancel(OCT_1, "INSURER");
		stripe.refundsGo(part -> result);

		assertThat(story.confirm(VISA).get("status").stringValue()).isEqualTo(result.name());
	}

	/** $1,825.00 a year from Jun 8, paid with a Mastercard, really starts Jun 15. */
	private void aCreditOf35() {
		story.addHiredAuto(JUN_8);
		story.payWith(MASTERCARD);
		story.correctDate(JUN_15);
	}

	/** $3,650.00 was paid with one card and $1,000.00 with the other, and all of it goes back. */
	private long aRefundNoCardCanTakeAlone() {
		story.addHiredAuto(JUN_15);
		long mastercard = story.payWith(MASTERCARD);
		story.cancel(0, "INSURER");
		return mastercard;
	}

	/** @return its id at Stripe */
	private String aPendingRefund() {
		story.cancel(OCT_1, "INSURER");
		stripe.refundsGo(part -> PROCESSING);
		assertThat(story.confirm(VISA).get("status").stringValue()).isEqualTo("PROCESSING");
		return stripe.refundsOf(visa).getFirst();
	}

}
