package com.policytrace.policy;

import static com.policytrace.DatabaseLocks.waitUntilBlocked;
import static com.policytrace.Story.change;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.signing.SigningGateway.State;

@IntegrationTest
class WithdrawTest {

	static final String NOTHING = "{\"amountDue\":\"0.00\",\"credit\":\"0.00\",\"inProgress\":\"0.00\",\"tooSmallToPay\":false}";

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transaction;

	@AfterEach
	void bothServicesWorkAgain() {
		docusign.reset();
		stripe.reset();
	}

	@Test
	void beforeSigningItClosesTheSignatureAndTheEnvelope() {
		Story story = new Story(port).issued("HIRED_AUTO");
		String envelope = story.envelope();

		JsonNode page = ok(story.withdraw(0));

		assertThat(page).isEqualTo(story.page());
		assertThat(page.get("status").stringValue()).isEqualTo("WITHDRAWN");
		assertThat(page.get("version").longValue()).isEqualTo(1);
		assertThat(page.get("coverages")).extracting(coverage -> coverage.get("status").stringValue())
			.containsExactly("WITHDRAWN", "WITHDRAWN");
		assertThat(page.get("annualTotal").stringValue()).isEqualTo("0.00");
		assertThat(signatureStatus(page)).isEqualTo("CLOSED");
		assertThat(page.get("openLines")).isEmpty();
		assertThat(docusign.envelope(envelope).state().status()).isEqualTo(State.Status.CANCELLED);
		assertThat(jdbc.sql("""
				select u.email || ': ' || e.reason from policy_events e join users u on u.id = e.actor_id
				where e.policy_id = ? and e.type = 'WITHDRAWN'
				""").param(story.policyId).query(String.class).list())
			.containsExactly(IntegrationTest.BROKER_EMAIL + ": Test reason");
		error(story.customer.post("/api/documents/" + story.documentId + "/sign", null), 409, "NOT_POSSIBLE_NOW");
		error(story.signOnPaper(story.broker, 1), 409, "NOT_POSSIBLE_NOW");
	}

	@Test
	void afterSigningEveryChargeIsReversedWithTheOppositeAmount() {
		Story story = new Story(port).issued("HIRED_AUTO").signed(docusign);
		JsonNode documents = story.page().get("documents");

		JsonNode page = ok(story.withdraw(1));

		assertThat(page.get("openLines")).extracting(line -> line.get("type").stringValue() + " "
				+ line.get("coverageName").stringValue() + " " + line.get("amount").stringValue())
			.containsExactly("PREMIUM General liability 7300.00", "PREMIUM Hired and non-owned auto 1825.00",
					"REVERSAL General liability -7300.00", "REVERSAL Hired and non-owned auto -1825.00");
		assertThat(page.get("account").toString()).isEqualTo(NOTHING);
		assertThat(page.get("documents")).as("signed stays signed, with its date").isEqualTo(documents);
		assertThat(signatureStatus(page)).isEqualTo("SIGNED");
		assertThat(error(story.pay(story.customer), 409, "NOT_POSSIBLE_NOW")).isEqualTo("There is nothing to pay.");
		assertThat(ok(story.refreshSignature(story.customer)).toString())
			.isEqualTo("{\"status\":\"SIGNED\",\"policyId\":" + story.policyId + ",\"policyStatus\":\"WITHDRAWN\"}");
	}

	@Test
	void aDeclinedSignatureIsClosedToo() {
		Story story = new Story(port).issued();
		docusign.set(story.envelope(), State.Status.DECLINED);
		ok(story.refreshSignature(story.customer));

		assertThat(signatureStatus(ok(story.withdraw(0)))).isEqualTo("CLOSED");
	}

	@Test
	void anOpenPaymentPageIsClosedFirst() {
		Story story = new Story(port).issued().signed(docusign);
		long payment = story.pressPay();
		assertThat(story.page().get("account").get("inProgress").stringValue()).isEqualTo("7300.00");

		JsonNode page = ok(story.withdraw(1));

		assertThat(stripe.state(FakeStripe.sessionOf(payment)).status()).isEqualTo(PageState.Status.CLOSED);
		assertThat(page.get("payments").get(0).get("status").stringValue()).isEqualTo("CLOSED");
		assertThat(page.get("payments").get(0).get("reason").stringValue())
			.isEqualTo("This payment page was closed because the policy was being withdrawn.");
		assertThat(page.get("account").toString()).isEqualTo(NOTHING);
		assertThat(story.payment(payment).get("url").isNull()).isTrue();
	}

	/** SPEC 9, rule 3. */
	@Test
	void aCustomerWhoPaidAMomentAgoKeepsThePolicy() {
		Story story = new Story(port).issued().signed(docusign);
		stripe.customerPays(FakeStripe.sessionOf(story.pressPay()), FakeStripe.VISA);

		assertThat(error(story.withdraw(1), 409, "POLICY_ALREADY_PAID"))
			.isEqualTo("The customer has just paid. The policy is active and can no longer be withdrawn.");

		JsonNode page = story.page();
		assertThat(page.get("status").stringValue()).isEqualTo("ACTIVE");
		assertThat(page.get("payments").get(0).get("status").stringValue()).isEqualTo("SUCCEEDED");
		assertThat(page.get("coverages").get(0).get("status").stringValue()).isEqualTo("CONFIRMED");
		error(story.withdraw(page.get("version").longValue()), 409, "NOT_POSSIBLE_NOW");
	}

	/** SPEC 9, rule 4. */
	@Test
	void whenStripeDoesNotAnswerNothingChanges() {
		Story story = new Story(port).issued().signed(docusign);
		long payment = story.pressPay();
		JsonNode before = story.page();
		stripe.setDown(true);

		assertThat(error(story.withdraw(1), 502, "STRIPE_UNAVAILABLE"))
			.isEqualTo("Stripe did not answer. Nothing was changed. Please try again.");

		assertThat(story.page()).isEqualTo(before);
		assertThat(stripe.state(FakeStripe.sessionOf(payment)).status()).isEqualTo(PageState.Status.OPEN);
	}

	@Test
	void whenOnlyDocusignFailsTheWithdrawalStillCounts() {
		Story story = new Story(port).issued();
		String envelope = story.envelope();
		docusign.setDown(true);

		assertThat(ok(story.withdraw(0)).get("status").stringValue()).isEqualTo("WITHDRAWN");

		docusign.set(envelope, State.Status.SIGNED);
		docusign.reset();
		assertThat(ok(story.refreshSignature(story.customer)).toString()).as("a signature that comes too late")
			.isEqualTo("{\"status\":\"CLOSED\",\"policyId\":" + story.policyId + ",\"policyStatus\":\"WITHDRAWN\"}");
	}

	/** The customer opens a new page after we closed the old one, and before the withdrawal is saved. */
	@Test
	void aNewPageOpenedInBetweenStopsTheWithdrawal() {
		Story story = new Story(port).issued().signed(docusign);
		story.pressPay();
		String[] key = key();

		CompletableFuture<HttpResponse<String>> withdrawal = transaction.execute(status -> {
			// The withdrawal has to save this key too. So it waits here, after it has closed the page.
			jdbc.sql("""
					insert into idempotency_keys (user_id, key, action, response_status, created_at)
					select id, ?, 'in the way', 200, now() from users where email = ?
					""").params(key[1], IntegrationTest.BROKER_EMAIL).update();
			CompletableFuture<HttpResponse<String>> started = CompletableFuture.supplyAsync(
					() -> story.broker.post("/api/policies/" + story.policyId + "/withdraw", change(1), key));
			waitUntilBlocked(jdbc, 1);
			created(story.pay(story.customer));
			status.setRollbackOnly();
			return started;
		});

		assertThat(error(withdrawal.join(), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("The customer opened the payment page a moment ago. Please try again.");
		assertThat(story.status()).isEqualTo("AWAITING_PAYMENT");
		assertThat(story.page().get("account").get("inProgress").stringValue()).isEqualTo("7300.00");
		ok(story.withdraw(1));
	}

	/** We stopped after Stripe closed the page and before we saved it. Doing it again works. */
	@Test
	void aStopAfterStripeClosedThePageCanBeRepeated() {
		Story story = new Story(port).issued().signed(docusign);
		story.pressPay();
		stripe.beforeAnswer(action -> {
			throw new IllegalStateException("The server stopped");
		});
		error(story.withdraw(1), 500, "INTERNAL_ERROR");
		stripe.reset();
		assertThat(story.status()).isEqualTo("AWAITING_PAYMENT");

		assertThat(ok(story.withdraw(1)).get("account").toString()).isEqualTo(NOTHING);
	}

	/** Refused before Stripe is asked, so the customer's page stays open. */
	@Test
	void anOldVersionOrAMissingReasonChangesNothing() {
		Story story = new Story(port).issued().signed(docusign);
		long payment = story.pressPay();

		error(story.withdraw(0), 409, "POLICY_CHANGED");
		error(story.broker.post("/api/policies/" + story.policyId + "/withdraw", "{\"version\":1}", key()), 400,
				"VALIDATION_FAILED");
		error(story.broker.post("/api/policies/" + story.policyId + "/withdraw", change(1)), 400,
				"IDEMPOTENCY_KEY_MISSING");

		assertThat(stripe.state(FakeStripe.sessionOf(payment)).status()).isEqualTo(PageState.Status.OPEN);
		assertThat(story.status()).isEqualTo("AWAITING_PAYMENT");
	}

	/** The policy has a new version by now, but the same request still gets its first answer. */
	@Test
	void repeatingTheSameRequestGivesTheFirstAnswer() {
		Story story = new Story(port).issued();
		String path = "/api/policies/" + story.policyId + "/withdraw";
		String[] key = key();
		JsonNode first = ok(story.broker.post(path, change(0), key));

		assertThat(ok(story.broker.post(path, change(0), key))).isEqualTo(first);
	}

	@Test
	void twiceIsRefused() {
		Story story = new Story(port).issued();
		ok(story.withdraw(0));

		assertThat(error(story.withdraw(1), 409, "NOT_POSSIBLE_NOW")).isEqualTo("This policy is already withdrawn.");
	}

	private static String signatureStatus(JsonNode page) {
		return page.get("documents").get(0).get("signature").get("status").stringValue();
	}

}
