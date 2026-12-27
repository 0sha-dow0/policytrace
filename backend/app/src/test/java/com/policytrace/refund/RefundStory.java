package com.policytrace.refund;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;

import tools.jackson.databind.JsonNode;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.ChangeStory;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.fake.FakeStripe.SignedMessage;
import com.policytrace.ledger.Ledger;

/**
 * The policy of SPEC 4.6: Jan 1, 2026 to Jan 1, 2027, a main cover of $3,650.00 a year, paid with a Visa card. Days
 * are counted from its start, so Jun 15 is day 165. Everything goes through the real API.
 */
public class RefundStory extends ChangeStory {

	public static final int JUN_8 = 158;

	public static final int JUN_15 = 165;

	public static final int OCT_1 = 273;

	private final FakeStripe stripe;

	private final JdbcClient jdbc;

	private final Ledger ledger;

	private final RefundViews views;

	private final int port;

	public RefundStory(int port, ApplicationContext app) {
		super(port, app.getBean(FakeDocusign.class), app.getBean(FakeStripe.class), "250000.00");
		this.port = port;
		stripe = app.getBean(FakeStripe.class);
		jdbc = app.getBean(JdbcClient.class);
		ledger = app.getBean(Ledger.class);
		views = app.getBean(RefundViews.class);
		active();
	}

	public static String day(int number) {
		return LocalDate.of(2026, 1, 1).plusDays(number).toString();
	}

	/** @return our id of the payment */
	public long payWith(String card) {
		long payment = pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), card);
		assertThat(payment(payment).get("status").stringValue()).isEqualTo("SUCCEEDED");
		return payment;
	}

	/** The $1,825.00 add-on, signed and charged but not paid. */
	public void addHiredAuto(int day) {
		added(AUTO, day(day));
	}

	/** The date of the $1,825.00 add-on. @return the policy page */
	public JsonNode correctDate(int day) {
		return ok(tryToCorrectDate(day));
	}

	public HttpResponse<String> tryToCorrectDate(int day) {
		return correctDate(AUTO, version(), day(day));
	}

	// Cancelling and refunds

	public JsonNode preview(int day, String by) {
		return ok(broker.post("/api/policies/" + policyId + "/cancellation/preview",
				"{\"cancelledOn\":\"" + day(day) + "\",\"cancelledBy\":\"" + by + "\"}"));
	}

	public HttpResponse<String> tryToCancel(TestBrowser person, int day, String by, long version, String... key) {
		return person.post("/api/policies/" + policyId + "/cancellation", "{\"cancelledOn\":\"" + day(day)
				+ "\",\"cancelledBy\":\"" + by + "\",\"version\":" + version + ",\"reason\":\"Business closed.\"}", key);
	}

	/** @return the policy page */
	public JsonNode cancel(int day, String by) {
		return ok(tryToCancel(broker, day, by, version(), key()));
	}

	public HttpResponse<String> approveCredit() {
		return broker.post("/api/policies/" + policyId + "/credit-refund", "{\"version\":" + version() + "}", key());
	}

	/** As in our database, without asking Stripe. Newest first. */
	public List<RefundViews.View> refunds() {
		return views.of(policyId).refunds();
	}

	public RefundViews.View refund() {
		return refunds().getFirst();
	}

	/** Opens the newest refund, which asks Stripe. */
	public JsonNode openRefund() {
		return ok(customer.get("/api/refunds/" + refund().id()));
	}

	public JsonNode cards() {
		return ok(customer.get("/api/refunds/" + refund().id() + "/cards"));
	}

	public String cardId(String last4) {
		for (JsonNode card : cards().get("cards")) {
			if (card.get("last4").stringValue().equals(last4)) {
				return card.get("cardId").stringValue();
			}
		}
		throw new AssertionError("No card ending in " + last4);
	}

	public JsonNode confirm(String last4) {
		return ok(confirm(customer, "{\"cardId\":\"" + cardId(last4) + "\"}", key()));
	}

	public JsonNode confirmSplit() {
		return ok(confirm(customer, "{\"split\":true}", key()));
	}

	public HttpResponse<String> confirm(TestBrowser person, String body, String... key) {
		return person.post("/api/refunds/" + refund().id() + "/confirm", body, key);
	}

	public HttpResponse<String> retry(TestBrowser person, String... key) {
		return person.post("/api/refunds/" + refund().id() + "/retry", null, key);
	}

	/** Like Stripe: no login, no cookies, no CSRF token. */
	public HttpResponse<String> send(SignedMessage message) {
		return new TestBrowser(port).post("/api/webhooks/stripe", message.body(), "Stripe-Signature",
				message.signature());
	}

	// What is true now

	/** For example: SUCCEEDED 1242.00 [4242 SUCCEEDED 1242.00] */
	public String refundInWords() {
		RefundViews.View refund = refund();
		return refund.status() + " " + refund.amount() + " "
				+ refund.parts().stream().map(part -> part.cardLast4() + " " + part.status() + " " + part.amount()).toList();
	}

	/** Type and amount of every entry after the first ones. */
	public List<String> entriesAfter(int count) {
		return ledger.entries(policyId).stream().skip(count).map(entry -> entry.type() + " " + entry.amount()).toList();
	}

	public int entries() {
		return ledger.entries(policyId).size();
	}

	/** Type and author of each event about refunds, in order. */
	public List<String> refundEvents() {
		return jdbc.sql("""
				select e.type || ' ' || coalesce(e.actor_service, u.role) from policy_events e
				left join users u on u.id = e.actor_id
				where e.policy_id = ? and e.type like '%REFUND%' order by e.id
				""").param(policyId).query(String.class).list();
	}

}
