package com.policytrace.reconciliation;

import static com.policytrace.Story.error;
import static com.policytrace.Story.ok;
import static com.policytrace.fake.FakeStripe.VISA;
import static com.policytrace.fake.FakeStripe.sessionOf;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.FAILED;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.PROCESSING;
import static com.policytrace.payment.PaymentGateway.RefundState.Status.SUCCEEDED;
import static com.policytrace.refund.RefundStory.JUN_15;
import static com.policytrace.refund.RefundStory.OCT_1;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.InJuly2026;
import com.policytrace.fake.FakeStripe;
import com.policytrace.refund.RefundStory;

/**
 * Comparing with Stripe and the check button, over real HTTP. Other tests share the database, so these look only at
 * the rows of their own policy. The sums are in ComparisonTest and DemoDataTest.
 */
@InJuly2026
class ReconciliationTest {

	static final String PAID_3650 = "PAYMENT 3650.00 Paid, 3650.00 Paid, difference 0.00, matches";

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

	// The comparison

	@Test
	void aRowHasEverythingThePageShows() {
		JsonNode comparison = compare();
		JsonNode row = rows(comparison).getFirst();
		JsonNode page = story.page();

		assertThat(comparison.propertyNames()).containsExactly("checkedAt", "payments", "refunds", "notMatching", "rows");
		assertThat(comparison.get("payments").propertyNames()).containsExactly("count", "ours", "stripe", "difference");
		assertThat(row.toString()).isEqualTo("""
				{"kind":"PAYMENT","id":%d,"policyId":%d,"policyNumber":"%s","customer":"Maple Street Diner","date":%s,\
				"demo":false,"stripeId":"pi_fake_%d","ours":"3650.00","stripe":"3650.00","difference":"0.00","matches":true,\
				"ourStatus":"Paid","stripeStatus":"Paid"}""".formatted(visa, story.policyId,
				page.get("number").stringValue(), page.get("payments").get(0).get("completedAt"), visa));
	}

	@Test
	void anOpenPageIsComparedByThePage() {
		story.addHiredAuto(JUN_15);
		long pending = story.pressPay();

		assertThat(inWords()).containsExactly(
				"PAYMENT 0.00 Waiting for payment, 0.00 Waiting for payment, difference 0.00, matches", PAID_3650);
		assertThat(rows().getFirst().get("stripeId").stringValue()).isEqualTo(sessionOf(pending));
	}

	@Test
	void whatMovedNoMoneyIsLeftOut() {
		story.addHiredAuto(JUN_15);
		long expired = story.pressPay();
		stripe.pageExpires(sessionOf(expired));
		story.payment(expired);
		stripe.setDown(true);
		error(story.pay(story.customer), 502, "STRIPE_UNAVAILABLE");
		stripe.reset();
		long declined = story.pressPay();
		story.send(stripe.declined(declined, "The card was declined."));
		stripe.customerPays(sessionOf(declined), VISA);
		story.payment(declined);

		assertThat(story.page().get("payments")).as("closed, failed, declined and paid, and the first one").hasSize(5);
		assertThat(inWords())
			.containsExactly("PAYMENT 1000.00 Paid, 1000.00 Paid, difference 0.00, matches", PAID_3650);
	}

	@Test
	void aWrongAmountAtStripeIsShownAndNeverCorrected() {
		stripe.changeAmount(sessionOf(visa), "3649.99");

		String wrong = "PAYMENT 3650.00 Paid, 3649.99 Paid, difference -0.01, DOES NOT MATCH";
		assertThat(inWords()).containsExactly(wrong);
		checkFirstRow();
		assertThat(inWords()).containsExactly(wrong);
	}

	@Test
	void aRefundIsComparedWhileItIsOnItsWayAndWhenItIsDone() {
		aCreditOf920();
		assertThat(inWords()).as("nobody has chosen a card, so Stripe knows nothing").containsExactly(PAID_3650);

		stripe.refundsGo(part -> PROCESSING);
		story.confirm(VISA);
		assertThat(inWords()).containsExactly("REFUND 920.00 On its way, 920.00 On its way, difference 0.00, matches",
				PAID_3650);

		stripe.refundGoes(refundAtStripe(), SUCCEEDED);
		story.openRefund();
		assertThat(inWords()).containsExactly("REFUND 920.00 Refunded, 920.00 Refunded, difference 0.00, matches",
				PAID_3650);
		assertThat(rows().getFirst().get("stripeId").stringValue()).isEqualTo(refundAtStripe());
	}

	@Test
	void aFailedRefundCountsNothingAndItsNextAttemptDoes() {
		aCreditOf920();
		stripe.refundsGo(part -> FAILED);
		story.confirm(VISA);
		assertThat(inWords()).containsExactly("REFUND 0.00 Failed, 0.00 Failed, difference 0.00, matches", PAID_3650);

		stripe.refundsGo(part -> SUCCEEDED);
		ok(story.retry(story.customer, RefundStory.key()));

		assertThat(stripe.refundsOf(visa)).hasSize(2);
		assertThat(inWords()).as("the failed attempt is not a refund that we do not know").containsExactly(
				"REFUND 920.00 Refunded, 920.00 Refunded, difference 0.00, matches", PAID_3650);
	}

	@Test
	void aRefundMadeAtStripeItselfIsNotInOurRecords() {
		String byHand = stripe.refundedByHand("pi_fake_" + visa, "12.50");

		assertThat(inWords()).containsExactly(
				"REFUND 0.00 Not in our records, 12.50 Refunded, difference 12.50, DOES NOT MATCH", PAID_3650);
		JsonNode row = rows().getFirst();
		assertThat(row.get("id").isNull()).isTrue();
		assertThat(row.get("stripeId").stringValue()).isEqualTo(byHand);
		assertThat(row.get("policyId").longValue()).isEqualTo(story.policyId);
	}

	@Test
	void aPaymentThatWasSentBackIsAPaymentAndARefund() {
		story.addHiredAuto(JUN_15);
		long closed = story.pressPay();
		stripe.pageExpires(sessionOf(closed));
		story.payment(closed);
		story.payWith(VISA);
		stripe.customerPays(sessionOf(closed), VISA);
		assertThat(story.send(stripe.paid(sessionOf(closed))).statusCode()).isEqualTo(200);

		assertThat(inWords()).containsExactly(
				"PAYMENT 1000.00 Paid, then sent back, 1000.00 Paid, then sent back, difference 0.00, matches",
				"REFUND 1000.00 Sent back, 1000.00 Sent back, difference 0.00, matches",
				"PAYMENT 1000.00 Paid, 1000.00 Paid, difference 0.00, matches", PAID_3650);
		assertThat(rows().getFirst().get("id").longValue()).isEqualTo(closed);
		assertThat(rows().get(1).get("id").isNull())
			.as("not a part of a refund, so its number must never look like one")
			.isTrue();

		stripe.refundGoes(stripe.refundsOf(closed).getFirst(), FAILED);
		assertThat(inWords()).first()
			.isEqualTo("REFUND 1000.00 Sent back, 0.00 Failed, difference -1000.00, DOES NOT MATCH");
	}

	/** When it was done, or else when it was started. For a refund that is not ours, Stripe's date. */
	@Test
	void everyRowHasADate() {
		story.addHiredAuto(JUN_15);
		long pending = story.pressPay();
		assertThat(dates()).containsExactly(saved("payments", "created_at", pending),
				saved("payments", "completed_at", visa));
		stripe.customerPays(sessionOf(pending), VISA);
		story.payment(pending);
		assertThat(dates()).containsExactly(saved("payments", "completed_at", pending),
				saved("payments", "completed_at", visa));

		aCreditOf920();
		stripe.refundsGo(part -> PROCESSING);
		story.confirm(VISA);
		long part = rows().getFirst().get("id").longValue();
		assertThat(dates()).first().isEqualTo(saved("refund_parts", "created_at", part));
		stripe.refundGoes(refundAtStripe(), SUCCEEDED);
		check("REFUND", part);
		assertThat(dates()).first().isEqualTo(saved("refund_parts", "completed_at", part));

		Instant before = Instant.now();
		stripe.refundedByHand("pi_fake_" + visa, "12.50");
		assertThat(dates().getFirst()).as("Stripe's date, not one of July 2026").isBetween(before, Instant.now());
	}

	private List<Instant> dates() {
		return rows().stream().map(row -> Instant.parse(text(row, "date"))).toList();
	}

	private Instant saved(String table, String column, long id) {
		return jdbc.sql("select " + column + " from " + table + " where id = ?")
			.param(id)
			.query(OffsetDateTime.class)
			.single()
			.toInstant();
	}

	@Test
	void anIdThatStripeDoesNotKnowIsAnAnswerAndNoError() {
		aCreditOf920();
		story.confirm(VISA);
		String refund = refundAtStripe();
		stripe.forget(refund);
		String unknown = "REFUND 920.00 Refunded, 0.00 Not found at Stripe, difference -920.00, DOES NOT MATCH";
		assertThat(inWords()).containsExactly(unknown, PAID_3650);
		checkFirstRow();
		assertThat(inWords()).as("checking changes nothing").containsExactly(unknown, PAID_3650);

		stripe.forget("pi_fake_" + visa);
		assertThat(inWords()).containsExactlyInAnyOrder(unknown,
				"PAYMENT 3650.00 Paid, 0.00 Not found at Stripe, difference -3650.00, DOES NOT MATCH");
	}

	/** The fake refuses every question while a transaction is open, so this also shows that none is. */
	@Test
	void oneComparisonIsOneLineInTheLog() {
		long before = lastLogLine();

		JsonNode comparison = compare();

		assertThat(logAfter(before)).hasSize(1).first().asString()
			.startsWith("OUT OK Compare with Stripe: Compared " + comparison.get("payments").get("count") + " payments and "
					+ comparison.get("refunds").get("count") + " refund");
	}

	@Test
	void whenStripeIsDownThereIsNoComparisonAndOneLineSaysSo() {
		stripe.setDown(true);
		long before = lastLogLine();

		assertThat(error(story.broker.get("/api/reconciliation"), 502, "STRIPE_UNAVAILABLE"))
			.isEqualTo("Stripe did not answer. Nothing was changed. Please try again.");

		assertThat(logAfter(before)).hasSize(1).first().asString().startsWith("OUT FAILED");
	}

	// The check button

	@Test
	void aPaidPageWhoseMessageGotLostBecomesPaid() {
		story.addHiredAuto(JUN_15);
		long payment = story.pressPay();
		stripe.customerPays(sessionOf(payment), VISA);
		assertThat(inWords()).containsExactly(
				"PAYMENT 0.00 Waiting for payment, 1000.00 Paid, difference 1000.00, DOES NOT MATCH", PAID_3650);
		int entries = story.entries();

		checkFirstRow();
		check("PAYMENT", payment);

		assertThat(inWords()).containsExactly("PAYMENT 1000.00 Paid, 1000.00 Paid, difference 0.00, matches", PAID_3650);
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
		assertThat(story.entries()).as("the ledger stays as it is").isEqualTo(entries);
		assertThat(events("PAID")).as("the first payment and this one, once").isEqualTo(2);
	}

	@Test
	void aPageThatExpiredIsClosedAndItsAmountIsDueAgain() {
		story.addHiredAuto(JUN_15);
		stripe.pageExpires(sessionOf(story.pressPay()));
		assertThat(inWords()).first()
			.isEqualTo("PAYMENT 0.00 Waiting for payment, 0.00 Closed, difference 0.00, DOES NOT MATCH");

		checkFirstRow();

		assertThat(inWords()).containsExactly(PAID_3650);
		assertThat(story.account()).isEqualTo("due 1000.00, credit 0.00, in progress 0.00");
	}

	/** Cannot happen, because the page is made with our amount. If it does, a person has to look at it. */
	@Test
	void aPageThatWasPaidWithAnotherAmountIsNotSaved() {
		story.addHiredAuto(JUN_15);
		long payment = story.pressPay();
		stripe.customerPays(sessionOf(payment), VISA);
		stripe.changeAmount(sessionOf(payment), "999.00");

		checkFirstRow();

		assertThat(inWords()).first()
			.isEqualTo("PAYMENT 0.00 Waiting for payment, 999.00 Paid, difference 999.00, DOES NOT MATCH");
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 1000.00");
	}

	@Test
	void aRefundOnItsWayBecomesDone() {
		aCreditOf920();
		stripe.refundsGo(part -> PROCESSING);
		story.confirm(VISA);
		stripe.refundGoes(refundAtStripe(), SUCCEEDED);
		assertThat(inWords()).first()
			.isEqualTo("REFUND 920.00 On its way, 920.00 Refunded, difference 0.00, DOES NOT MATCH");

		checkFirstRow();

		assertThat(inWords()).first().isEqualTo("REFUND 920.00 Refunded, 920.00 Refunded, difference 0.00, matches");
		assertThat(story.refundInWords()).isEqualTo("SUCCEEDED 920.00 [4242 SUCCEEDED 920.00]");
		assertThat(stripe.refundsOf(visa)).hasSize(1);
	}

	/** Banks can return money days after Stripe called the refund a success, and the message can get lost. */
	@Test
	void aDoneRefundThatFailedLaterOpensTheCreditAgain() {
		aCreditOf920();
		story.confirm(VISA);
		stripe.refundGoes(refundAtStripe(), FAILED);
		assertThat(inWords()).first()
			.isEqualTo("REFUND 920.00 Refunded, 0.00 Failed, difference -920.00, DOES NOT MATCH");
		int entries = story.entries();

		checkFirstRow();

		assertThat(inWords()).first().isEqualTo("REFUND 0.00 Failed, 0.00 Failed, difference 0.00, matches");
		assertThat(story.refundInWords()).isEqualTo("FAILED 920.00 [4242 FAILED 920.00]");
		assertThat(story.account()).isEqualTo("due 0.00, credit 920.00, in progress 0.00");
		assertThat(story.entries()).isEqualTo(entries);
		checkFirstRow();
		assertThat(events("REFUND_FAILED")).isEqualTo(1);
	}

	/** We stopped before Stripe heard of the refund, or before we heard its answer. */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aRefundWithoutAnAnswerIsFinishedOnce(boolean stripeHasIt) {
		aCreditOf920();
		if (stripeHasIt) {
			AtomicBoolean stopped = new AtomicBoolean();
			stripe.beforeAnswer(action -> {
				if (action.equals("refund") && !stopped.getAndSet(true)) {
					throw new IllegalStateException("The server stopped");
				}
			});
			story.confirm(story.customer, "{\"cardId\":\"" + visa + "\"}", RefundStory.key());
		}
		else {
			String card = story.cardId(VISA);
			stripe.setDown(true);
			ok(story.confirm(story.customer, "{\"cardId\":\"" + card + "\"}", RefundStory.key()));
			stripe.reset();
		}
		assertThat(inWords()).first()
			.isEqualTo("REFUND 920.00 On its way, " + (stripeHasIt ? "920.00 Refunded, difference 0.00"
					: "0.00 Not found at Stripe, difference -920.00") + ", DOES NOT MATCH");

		checkFirstRow();

		assertThat(inWords()).first().isEqualTo("REFUND 920.00 Refunded, 920.00 Refunded, difference 0.00, matches");
		assertThat(stripe.refunded(visa)).isEqualTo(new BigDecimal("920.00"));
	}

	@Test
	void whatIsAlreadyRightStaysAsItIs() {
		check("PAYMENT", visa);
		aCreditOf920();
		story.confirm(VISA);
		long version = story.version();

		checkFirstRow();

		assertThat(story.refundInWords()).isEqualTo("SUCCEEDED 920.00 [4242 SUCCEEDED 920.00]");
		assertThat(story.version()).isEqualTo(version);
		assertThat(events("REFUND_SUCCEEDED")).isEqualTo(1);
	}

	@Test
	void whenStripeIsDownTheCheckChangesNothing() {
		story.addHiredAuto(JUN_15);
		long payment = story.pressPay();
		stripe.setDown(true);

		error(tryToCheck("{\"kind\":\"PAYMENT\",\"id\":" + payment + "}"), 502, "STRIPE_UNAVAILABLE");

		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 1000.00");
	}

	@ParameterizedTest
	@CsvSource({ "PAYMENT, 999999", "REFUND, 999999", "PAYMENT, -1", "REFUND, -1" })
	void aRecordThatDoesNotExistIsNotFound(String kind, long id) {
		error(tryToCheck("{\"kind\":\"" + kind + "\",\"id\":" + id + "}"), 404, "NOT_FOUND");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "{\"kind\":\"CLAIM\",\"id\":1} | kind", "{\"id\":1} | kind",
			"{\"kind\":\"PAYMENT\"} | id", "{\"kind\":\"PAYMENT\",\"id\":\"x\"} | id" })
	void aRequestThatIsNotCompleteSaysWhatIsWrong(String body, String field) {
		HttpResponse<String> response = tryToCheck(body);

		error(response, 400, "VALIDATION_FAILED");
		assertThat(RefundStory.JSON.readTree(response.body()).get("fields").propertyNames()).containsExactly(field);
	}

	/** Cancelled by the insurer on Oct 1, so $920.00 of the $3,650.00 goes back. */
	private void aCreditOf920() {
		story.cancel(OCT_1, "INSURER");
	}

	private String refundAtStripe() {
		return stripe.refundsOf(visa).getFirst();
	}

	private JsonNode compare() {
		return ok(story.broker.get("/api/reconciliation"));
	}

	private List<JsonNode> rows() {
		return rows(compare());
	}

	private List<JsonNode> rows(JsonNode comparison) {
		List<JsonNode> ours = new ArrayList<>();
		for (JsonNode row : comparison.get("rows")) {
			if (row.get("policyId").longValue() == story.policyId) {
				ours.add(row);
			}
		}
		return ours;
	}

	private List<String> inWords() {
		return rows().stream()
			.map(row -> "%s %s %s, %s %s, difference %s, %s".formatted(text(row, "kind"), text(row, "ours"),
					text(row, "ourStatus"), text(row, "stripe"), text(row, "stripeStatus"), text(row, "difference"),
					row.get("matches").booleanValue() ? "matches" : "DOES NOT MATCH"))
			.toList();
	}

	private static String text(JsonNode row, String field) {
		return row.get(field).stringValue();
	}

	/** Presses "Check with Stripe" on our first row. */
	private void checkFirstRow() {
		JsonNode row = rows().getFirst();
		check(text(row, "kind"), row.get("id").longValue());
	}

	private void check(String kind, long id) {
		HttpResponse<String> response = tryToCheck("{\"kind\":\"" + kind + "\",\"id\":" + id + "}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(204);
		assertThat(response.body()).isEmpty();
	}

	private HttpResponse<String> tryToCheck(String body) {
		return story.broker.post("/api/reconciliation/check", body);
	}

	private long events(String type) {
		return jdbc.sql("select count(*) from policy_events where policy_id = ? and type = ?")
			.params(story.policyId, type)
			.query(Long.class)
			.single();
	}

	private long lastLogLine() {
		return jdbc.sql("select max(id) from integration_events").query(Long.class).single();
	}

	private List<String> logAfter(long id) {
		return jdbc.sql("""
				select direction || ' ' || result || ' ' || action || ': ' || summary from integration_events where id > ?
				""")
			.param(id)
			.query(String.class)
			.list();
	}

}
