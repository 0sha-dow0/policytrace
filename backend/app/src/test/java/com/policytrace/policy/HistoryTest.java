package com.policytrace.policy;

import static com.policytrace.ChangeStory.AUTO;
import static com.policytrace.ChangeStory.LIQUOR;
import static com.policytrace.ChangeStory.text;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import com.policytrace.ChangeStory;
import com.policytrace.InJuly2026;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.payment.PaymentGateway.RefundState;
import com.policytrace.refund.RefundStory;
import com.policytrace.signing.SigningGateway.State;

/** What happened to a policy, as people read it. Each line is: title, who or which service, reason, values. */
@InJuly2026
class HistoryTest {

	@LocalServerPort
	int port;

	@Autowired
	ApplicationContext app;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@AfterEach
	void refundsWorkAgain() {
		stripe.reset();
	}

	@Test
	void anEventIsExactlyAsInTheContract() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15").allPaid();
		ok(story.correctDate(AUTO, story.version(), "2026-06-08"));

		JsonNode history = ok(story.customer.get("/api/policies/" + story.policyId + "/history"));

		assertThat(history).isEqualTo(ok(story.broker.get("/api/policies/" + story.policyId + "/history")));
		JsonNode newest = history.get(0);
		assertThat(newest).isEqualTo(Story.JSON.readTree("""
				{ "id": %s, "type": "DATE_CORRECTED", "title": "Coverage date corrected", "who": "Broker", "service": null,
				  "recordedOn": "2026-07-06", "recordedAt": %s, "reason": "Wrong date entered",
				  "details": [ { "label": "Hired and non-owned auto starts", "before": "Jun 15, 2026",
				    "after": "Jun 8, 2026" } ] }
				""".formatted(newest.get("id"), newest.get("recordedAt"))));
	}

	@Test
	void theWholeLifeOfAPolicy() {
		RefundStory story = new RefundStory(port, app);
		created(story.add(story.version(), LIQUOR, "2026-06-15"));
		ok(story.withdrawCoverage(LIQUOR, story.version()));
		story.addHiredAuto(RefundStory.JUN_15);
		long payment = story.pressPay();
		story.send(stripe.declined(payment, "The card has expired."));
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.MASTERCARD);
		story.payment(payment);
		ok(story.correctPrice(story.version(), "annualSales", "240000.00", "limit", "TWO_MILLION"));
		story.pressPay();
		ok(story.correctPrice(story.version(), "annualSales", "200000.00", "limit", "ONE_MILLION", "businessType",
				"BAKERY"));
		ok(story.correctCustomer("Maple Street Kitchen", story.email));
		ok(story.approveCredit());
		story.correctDate(RefundStory.JUN_15 + 1);
		stripe.refundsGo(request -> RefundState.Status.FAILED);
		story.confirm("4242");
		stripe.refundsGo(request -> RefundState.Status.SUCCEEDED);
		ok(story.retry(story.customer, key()));
		story.cancel(RefundStory.OCT_1, "CUSTOMER");

		String amount = " [Amount: ";
		assertThat(lines(story)).containsExactly(
				"Policy issued, Broker", "Signed with DocuSign, Maple Street Kitchen",
				"Payment received, service:stripe" + amount + "$3,650.00]",
				"Coverage added, Broker [Liquor liability starts: Jun 15, 2026]",
				"Added coverage withdrawn, Broker, Test reason [Coverage: Liquor liability]",
				"Coverage added, Broker [Hired and non-owned auto starts: Jun 15, 2026]",
				"Signed with DocuSign, Maple Street Kitchen",
				"Card declined, service:stripe, The card has expired." + amount + "$1,000.00]",
				"Payment received, service:stripe" + amount + "$1,000.00]",
				"Price corrected, Broker, Wrong application form [Yearly sales: $250,000.00 > $240,000.00, "
						+ "Coverage limit: $1,000,000.00 > $2,000,000.00, Yearly price: $3,650.00 > $4,204.80]",
				"Payment page closed, service:stripe, Your amount changed. Please pay again." + amount + "$554.80]",
				"Price corrected, Broker, Wrong application form [Yearly sales: $240,000.00 > $200,000.00, "
						+ "Business type: Restaurant > Bakery, Coverage limit: $2,000,000.00 > $1,000,000.00, "
						+ "Yearly price: $4,204.80 > $1,460.00]",
				"Customer details corrected, Broker, Typing mistake "
						+ "[Business name: Maple Street Diner > Maple Street Kitchen]",
				"Refund of the credit approved, Broker", "Refund prepared, Broker" + amount + "$2,190.00]",
				"Coverage date corrected, Broker, Wrong date entered "
						+ "[Hired and non-owned auto starts: Jun 15, 2026 > Jun 16, 2026]",
				"Refund replaced, because the amount changed, Broker" + amount + "$2,190.00]",
				"Refund prepared, Broker" + amount + "$2,195.00]",
				"Card for the refund chosen, Maple Street Kitchen" + amount + "$2,195.00]",
				"Refund failed, service:stripe, The card has expired or was canceled." + amount + "$2,195.00]",
				"Refund paid out, service:stripe" + amount + "$2,195.00]",
				"Policy cancelled, Broker, Business closed. [Cancelled from: Oct 1, 2026, Asked by: The customer]",
				"Refund prepared, Broker" + amount + "$745.20]");
	}

	@Test
	void signingInOtherWaysAndWithdrawing() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();
		docusign.set(story.envelope(), State.Status.DECLINED);
		ok(story.refreshSignature(story.customer));
		ok(story.signOnPaper(story.broker, story.version()));
		long payment = story.pressPay();
		ok(story.withdraw(story.version()));
		String page = FakeStripe.sessionOf(payment);
		stripe.customerPays(page, FakeStripe.VISA);
		var late = stripe.paid(page);
		new TestBrowser(port).post("/api/webhooks/stripe", late.body(), "Stripe-Signature", late.signature());

		assertThat(lines(story)).containsExactly("Policy issued, Broker", "Signature declined, Maple Street Diner",
				"Paper signature recorded (simulated), Broker, Test reason",
				"Payment page closed, service:stripe, This payment page was closed because the policy was being "
						+ "withdrawn. [Amount: $7,300.00]",
				"Policy withdrawn, Broker, Test reason",
				"Payment sent back, service:stripe, The policy was withdrawn before this payment arrived. The whole amount "
						+ "was sent back to your card. [Amount: $7,300.00]");
	}

	@Test
	void anotherCustomerCannotReadIt() {
		ChangeStory theirs = new ChangeStory(port, docusign, stripe).issued2026();
		Story mine = new Story(port);

		error(mine.customer.get("/api/policies/" + theirs.policyId + "/history"), 404, "NOT_FOUND");
	}

	/** Oldest first. */
	private static List<String> lines(Story story) {
		List<String> lines = new ArrayList<>();
		for (JsonNode event : ok(story.broker.get("/api/policies/" + story.policyId + "/history"))) {
			assertThat(event.get("who").isNull()).isNotEqualTo(event.get("service").isNull());
			List<String> values = new ArrayList<>();
			event.get("details").forEach(detail -> values.add(text(detail, "label") + ": "
					+ (detail.get("before").isNull() ? "" : text(detail, "before") + " > ") + text(detail, "after")));
			lines.addFirst(text(event, "title") + ", "
					+ (event.get("who").isNull() ? text(event, "service") : text(event, "who"))
					+ (event.get("reason").isNull() ? "" : ", " + text(event, "reason"))
					+ (values.isEmpty() ? "" : " " + values));
		}
		return lines;
	}

}
