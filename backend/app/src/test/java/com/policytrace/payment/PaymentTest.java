package com.policytrace.payment;

import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.fake.FakeStripe.SignedMessage;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.payment.PaymentGateway.Message.Type;
import com.policytrace.payment.PaymentGateway.PageState;

/** Paying, one step after the other. PaymentConcurrencyTest has the same steps at the same moment. */
@IntegrationTest
class PaymentTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@Autowired
	JdbcClient jdbc;

	Story story;

	@BeforeEach
	void aSignedPolicyWithTwoCoverages() {
		story = new Story(port).issued("HIRED_AUTO").signed(docusign);
	}

	@AfterEach
	void stripeWorksAgain() {
		stripe.reset();
	}

	@Test
	void payOpensAPageForExactlyTheOpenLinesAndReservesThem() {
		JsonNode link = created(story.pay(story.customer));

		long payment = link.get("id").longValue();
		assertThat(link.toString()).isEqualTo("{\"id\":" + payment + ",\"url\":\"http://localhost:5173/api/fake/stripe/"
				+ FakeStripe.sessionOf(payment) + "\"}");
		JsonNode page = story.page();
		expectAccount("0.00", "9125.00");
		assertThat(page.get("openLines")).isEmpty();
		assertThat(page.get("status").stringValue()).isEqualTo("AWAITING_PAYMENT");
		assertThat(page.get("version").longValue()).as("opening a page is no change to the policy").isEqualTo(1);
		assertThat(jdbc.sql("""
				select sum(e.amount) = p.amount from payments p
				join payment_lines l on l.payment_id = p.id join ledger_entries e on e.id = l.ledger_entry_id
				where p.id = ? group by p.amount
				""").param(payment).query(Boolean.class).single()).isTrue();

		JsonNode view = story.payment(payment);
		assertThat(view.propertyNames()).containsExactly("id", "amount", "status", "createdAt", "completedAt",
				"cardBrand", "cardLast4", "reason", "policyId", "policyStatus", "url");
		assertThat(view.get("url")).isEqualTo(link.get("url"));
	}

	@Test
	void aReturningCustomerWhoPaidActivatesThePolicy() {
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		assertThat(story.status()).as("paid at Stripe, but nobody asked yet").isEqualTo("AWAITING_PAYMENT");

		JsonNode view = story.payment(payment);

		assertThat(view.get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(view.get("policyStatus").stringValue()).isEqualTo("ACTIVE");
		assertThat(view.get("cardBrand").stringValue()).isEqualTo("visa");
		assertThat(view.get("cardLast4").stringValue()).isEqualTo("4242");
		assertThat(view.get("completedAt").isNull()).isFalse();
		assertThat(view.get("url").isNull()).isTrue();
		assertPaidOnce(payment);
		assertThat(jdbc.sql("select card_fingerprint from payments where id = ?")
			.param(payment)
			.query(String.class)
			.single()).isEqualTo("fingerprint-4242");
	}

	@Test
	void theMessageAloneActivatesThePolicy() {
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);

		ok200(send(stripe.paid(FakeStripe.sessionOf(payment))));

		assertPaidOnce(payment);
		assertThat(jdbc.sql("select type || ' ' || actor_service from policy_events where policy_id = ? and type = 'PAID'")
			.param(story.policyId)
			.query(String.class)
			.list()).containsExactly("PAID service:stripe");
	}

	/** SPEC 17: the same Stripe message sent 5 times is 1 payment. */
	@Test
	void theSameMessageFiveTimesAndTheReturnAreOnePayment() {
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(payment));

		for (int i = 0; i < 5; i++) {
			ok200(send(message));
		}
		story.payment(payment);
		ok200(send(stripe.paid(FakeStripe.sessionOf(payment))));

		assertPaidOnce(payment);
	}

	@Test
	void pressingPayAgainGivesTheSamePage() {
		JsonNode first = created(story.pay(story.customer));

		assertThat(created(story.pay(story.customer))).isEqualTo(first);
		assertThat(story.page().get("payments")).hasSize(1);
	}

	@Test
	void pressingPayAfterPayingRecordsThePaymentInsteadOfOpeningAPage() {
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);

		assertThat(error(story.pay(story.customer), 409, "NOT_POSSIBLE_NOW")).isEqualTo("There is nothing to pay.");

		assertPaidOnce(payment);
	}

	@Test
	void anExpiredPageIsClosedAndPayOpensANewOne() {
		long expired = story.pressPay();
		stripe.pageExpires(FakeStripe.sessionOf(expired));

		long next = story.pressPay();

		assertThat(next).isNotEqualTo(expired);
		assertThat(story.payment(expired).get("status").stringValue()).isEqualTo("CLOSED");
		assertThat(story.payment(expired).get("reason").stringValue())
			.isEqualTo("This payment page expired before it was paid.");
		expectAccount("0.00", "9125.00");
	}

	@Test
	void theMessageAboutAnExpiredPageOpensItsLinesAgain() {
		long payment = story.pressPay();
		stripe.pageExpires(FakeStripe.sessionOf(payment));
		SignedMessage message = stripe.closed(FakeStripe.sessionOf(payment));

		ok200(send(message));
		ok200(send(message));

		expectAccount("9125.00", "0.00");
		assertThat(eventsOfType("PAYMENT_CLOSED")).isEqualTo(1);
	}

	@Test
	void everyDeclinedCardGetsItsOwnRowAndThePageStaysOpen() {
		long payment = story.pressPay();
		SignedMessage first = stripe.declined(payment, "Your card was declined.");

		ok200(send(first));
		ok200(send(first));
		ok200(send(stripe.declined(payment, "Your card has insufficient funds.")));

		JsonNode payments = story.page().get("payments");
		assertThat(payments).extracting(row -> row.get("status").stringValue() + " " + row.get("amount").stringValue()
				+ " " + row.get("reason").stringValue(null))
			.containsExactly("FAILED 9125.00 Your card has insufficient funds.",
					"FAILED 9125.00 Your card was declined.", "PENDING 9125.00 null");
		expectAccount("0.00", "9125.00");
		assertThat(eventsOfType("PAYMENT_DECLINED")).isEqualTo(2);
		assertThat(jdbc.sql("select count(distinct stripe_session_id) from payments where policy_id = ?")
			.param(story.policyId)
			.query(Long.class)
			.single()).as("the same page").isEqualTo(1);

		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		ok200(send(stripe.paid(FakeStripe.sessionOf(payment))));
		assertPaidOnce(payment);
	}

	/** Messages can overtake each other. */
	@Test
	void aDeclinedCardReportedAfterTheSuccessChangesNothingElse() {
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		ok200(send(stripe.paid(FakeStripe.sessionOf(payment))));

		ok200(send(stripe.declined(payment, "Your card was declined.")));

		assertPaidOnce(payment);
		assertThat(story.page().get("payments")).hasSize(2);
	}

	@Test
	void whenStripeIsDownThePaymentFailsAndTheCustomerCanTryAgain() {
		stripe.setDown(true);
		assertThat(error(story.pay(story.customer), 502, "STRIPE_UNAVAILABLE"))
			.isEqualTo("Stripe did not answer. Nothing was changed. Please try again.");

		JsonNode failed = story.page().get("payments").get(0);
		assertThat(failed.get("status").stringValue()).isEqualTo("FAILED");
		assertThat(failed.get("reason").stringValue()).isEqualTo("The payment page could not be opened.");
		expectAccount("9125.00", "0.00");

		stripe.reset();
		assertThat(story.pressPay()).isNotEqualTo(failed.get("id").longValue());
	}

	@Test
	void whenStripeIsDownAnOpenPaymentStaysAsItIs() {
		long payment = story.pressPay();
		stripe.setDown(true);

		error(story.customer.get("/api/payments/" + payment), 502, "STRIPE_UNAVAILABLE");
		error(story.pay(story.customer), 502, "STRIPE_UNAVAILABLE");

		expectAccount("0.00", "9125.00");
	}

	/** Stripe opened the page, but we stopped before saving that. The next click finds the same page. */
	@Test
	void aStopAfterStripeOpenedThePageLosesNothing() {
		stripe.beforeAnswer(action -> {
			throw new IllegalStateException("The server stopped");
		});
		error(story.pay(story.customer), 500, "INTERNAL_ERROR");
		stripe.reset();
		long unfinished = story.page().get("payments").get(0).get("id").longValue();
		assertThat(story.payment(unfinished).get("url").isNull()).as("we do not know the page yet").isTrue();

		assertThat(story.pressPay()).isEqualTo(unfinished);

		assertThat(story.page().get("payments")).hasSize(1);
		ok(story.withdraw(1));
	}

	/** Another copy of the server withdraws while ours is still opening the page, for example during a deploy. */
	@Test
	void aPageThatIsClosedBeforeItWasSavedIsNotGivenToTheCustomer() {
		stripe.beforeAnswer(action -> jdbc.sql("update payments set status = 'CLOSED', completed_at = now() where policy_id = ?")
			.param(story.policyId)
			.update());

		assertThat(error(story.pay(story.customer), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This payment page was closed a moment ago. Please try again.");
	}

	/** Another copy of the server got the page while ours heard nothing. The customer still gets it. */
	@Test
	void aFailureWhileAnotherServerGotThePageIsNoFailure() {
		stripe.beforeAnswer(action -> {
			if (action.equals("open")) {
				long payment = story.page().get("payments").get(0).get("id").longValue();
				jdbc.sql("update payments set stripe_session_id = ? where id = ?")
					.params(FakeStripe.sessionOf(payment), payment)
					.update();
				throw new ServiceUnavailableException(IntegrationLog.STRIPE, "No answer in time", null);
			}
		});

		JsonNode link = created(story.pay(story.customer));

		assertThat(link.get("url").stringValue()).endsWith(FakeStripe.sessionOf(link.get("id").longValue()));
		assertThat(story.page().get("payments")).extracting(row -> row.get("status").stringValue())
			.containsExactly("PENDING");
	}

	/** The broker sees that a payment has started, but cannot pay for the customer. */
	@Test
	void onlyTheCustomerGetsTheAddressOfThePage() {
		long payment = story.pressPay();

		JsonNode forTheBroker = ok(story.broker.get("/api/payments/" + payment));

		assertThat(forTheBroker.get("url").isNull()).isTrue();
		assertThat(forTheBroker.get("status").stringValue()).isEqualTo("PENDING");
		assertThat(story.payment(payment).get("url").isNull()).isFalse();
	}

	/** We never heard about the page, and the broker withdraws instead of the customer trying again. */
	@Test
	void aPageWeNeverHeardAboutIsClosedToo() {
		stripe.beforeAnswer(action -> {
			throw new IllegalStateException("The server stopped");
		});
		error(story.pay(story.customer), 500, "INTERNAL_ERROR");
		stripe.reset();
		long unfinished = story.page().get("payments").get(0).get("id").longValue();

		ok(story.withdraw(1));

		assertThat(stripe.state(FakeStripe.sessionOf(unfinished)).status()).isEqualTo(PageState.Status.CLOSED);
	}

	@Test
	void theAmountAtStripeMustBeOurs() {
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		stripe.changeAmount(FakeStripe.sessionOf(payment), "9124.99");
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(payment));

		assertThat(send(message).statusCode()).isEqualTo(500);
		error(story.customer.get("/api/payments/" + payment), 500, "INTERNAL_ERROR");

		expectAccount("0.00", "9125.00");
		assertThat(received(message)).as("nothing is saved, so Stripe sends it again").isZero();
	}

	/** The real Stripe does not let anyone pay a closed page. If it ever happens, the money goes back. */
	@Test
	void aSecondPaymentIsSentBackOnce() {
		long closed = story.pressPay();
		stripe.pageExpires(FakeStripe.sessionOf(closed));
		story.paid(stripe);
		JsonNode before = story.page();
		stripe.customerPays(FakeStripe.sessionOf(closed), "4444");
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(closed));

		ok200(send(message));
		ok200(send(message));
		ok200(send(stripe.paid(FakeStripe.sessionOf(closed))));

		assertThat(sentBack(closed)).isEqualTo(1);
		JsonNode row = story.payment(closed);
		assertThat(row.get("status").stringValue()).isEqualTo("CLOSED");
		assertThat(row.get("reason").stringValue())
			.isEqualTo("You had already paid. The whole amount was sent back to your card.");
		assertThat(row.get("cardLast4").stringValue()).isEqualTo("4444");
		assertThat(eventsOfType("PAYMENT_SENT_BACK")).isEqualTo(1);
		assertThat(story.page().get("account")).isEqualTo(before.get("account"));
		assertThat(story.page().get("version")).isEqualTo(before.get("version"));
	}

	@Test
	void aPaymentAfterTheWithdrawalIsSentBack() {
		long payment = story.pressPay();
		ok(story.withdraw(1));
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);

		ok200(send(stripe.paid(FakeStripe.sessionOf(payment))));

		assertThat(sentBack(payment)).isEqualTo(1);
		assertThat(story.payment(payment).get("reason").stringValue())
			.isEqualTo("The policy was withdrawn before this payment arrived. The whole amount was sent back to your card.");
		assertThat(story.status()).isEqualTo("WITHDRAWN");
		expectAccount("0.00", "0.00");
	}

	/** The money went back, but we stopped before saving it. Stripe repeats the message, and we repeat the call. */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void sendingBackCanBeRepeatedAfterAStopOrAnOutage(boolean stripeDidIt) {
		long payment = story.pressPay();
		ok(story.withdraw(1));
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(payment));
		if (stripeDidIt) {
			stripe.beforeAnswer(action -> {
				if (action.equals("sendBack")) {
					throw new IllegalStateException("The server stopped");
				}
			});
		}
		else {
			stripe.setDown(true);
		}
		assertThat(send(message).statusCode()).isEqualTo(500);
		assertThat(received(message)).isZero();
		assertThat(eventsOfType("PAYMENT_SENT_BACK")).isZero();
		stripe.reset();

		ok200(send(message));

		assertThat(eventsOfType("PAYMENT_SENT_BACK")).isEqualTo(1);
		assertThat(story.payment(payment).get("reason").stringValue()).contains("sent back to your card");
	}

	@Test
	void aMessageWithAWrongSignatureIsRefusedAndChangesNothing() {
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(payment));

		error(send(new SignedMessage(message.body(), "wrong")), 400, "BAD_REQUEST");
		error(send(new SignedMessage(message.body() + " ", message.signature())), 400, "BAD_REQUEST");
		error(new TestBrowser(port).post("/api/webhooks/stripe", message.body()), 400, "BAD_REQUEST");
		error(send(new SignedMessage("x".repeat(1_000_001), "wrong")), 400, "BAD_REQUEST");

		assertThat(story.status()).isEqualTo("AWAITING_PAYMENT");
		assertThat(received(message)).isZero();
	}

	@Test
	void messagesThatAreNotForUsAreAnsweredAndLoggedAsIgnored() {
		List<SignedMessage> messages = List.of(stripe.message(Type.OTHER, null, null, null),
				stripe.message(Type.OTHER, null, story.pressPay(), null), stripe.paid("cs_test_of_another_app"),
				stripe.closed("cs_test_of_another_app"), stripe.declined(999_999, "No"),
				stripe.message(Type.PAGE_PAID, null, null, null));

		for (SignedMessage message : messages) {
			ok200(send(message));
			ok200(send(message));
			assertThat(jdbc.sql("select result from integration_events where external_id = ? and direction = 'IN'")
				.param(id(message))
				.query(String.class)
				.list()).containsExactly("IGNORED");
		}
		// The first one can also be about a demo payment, which is one of ours.
		assertThat(messages).extracting(message -> jdbc.sql("select summary from integration_events where external_id = ?")
			.param(id(message))
			.query(String.class)
			.single())
			.startsWith("Nothing to do for this message", "Nothing to do for this message",
					"Not about one of our payments");
		expectAccount("0.00", "9125.00");
	}

	/** Stripe says paid, then answers that it is still open. Better to be told again than to lose the payment. */
	@Test
	void aMessageThatStripeItselfDoesNotConfirmIsNotUsedUp() {
		long payment = story.pressPay();
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(payment));

		assertThat(send(message).statusCode()).isEqualTo(500);
		assertThat(received(message)).isZero();
	}

	@Test
	void nothingCanBePaidBeforeSigning() {
		Story unsigned = new Story(port).issued();

		assertThat(error(unsigned.pay(unsigned.customer), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("Please sign the policy first. There is nothing to pay yet.");
		assertThat(unsigned.page().get("payments")).isEmpty();
	}

	private void assertPaidOnce(long payment) {
		JsonNode page = story.page();
		assertThat(page.get("status").stringValue()).isEqualTo("ACTIVE");
		assertThat(page.get("version").longValue()).isEqualTo(2);
		assertThat(page.get("openLines")).isEmpty();
		expectAccount("0.00", "0.00");
		assertThat(page.get("payments")).filteredOn(row -> row.get("status").stringValue().equals("SUCCEEDED"))
			.singleElement()
			.satisfies(row -> assertThat(row.get("id").longValue()).isEqualTo(payment));
		assertThat(eventsOfType("PAID")).isEqualTo(1);
		assertThat(sentBack(payment)).isZero();
	}

	private void expectAccount(String amountDue, String inProgress) {
		assertThat(story.page().get("account").toString()).isEqualTo(
				"{\"amountDue\":\"" + amountDue + "\",\"credit\":\"0.00\",\"inProgress\":\"" + inProgress
						+ "\",\"tooSmallToPay\":false}");
	}

	private long eventsOfType(String type) {
		return jdbc.sql("select count(*) from policy_events where policy_id = ? and type = ?")
			.params(story.policyId, type)
			.query(Long.class)
			.single();
	}

	private long sentBack(long payment) {
		return stripe.sentBack().stream().filter(("pi_fake_" + payment)::equals).count();
	}

	private long received(SignedMessage message) {
		return jdbc.sql("select count(*) from integration_events where external_id = ? and direction = 'IN'")
			.param(id(message))
			.query(Long.class)
			.single();
	}

	private static String id(SignedMessage message) {
		return Story.JSON.readTree(message.body()).get("id").stringValue();
	}

	/** Like Stripe: no login, no cookies, no CSRF token. */
	private HttpResponse<String> send(SignedMessage message) {
		return new TestBrowser(port).post("/api/webhooks/stripe", message.body(), "Stripe-Signature",
				message.signature());
	}

	private static void ok200(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		assertThat(response.body()).isEmpty();
	}

}
