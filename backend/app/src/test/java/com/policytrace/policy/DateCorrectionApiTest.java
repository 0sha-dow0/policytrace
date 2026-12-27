package com.policytrace.policy;

import static com.policytrace.ChangeStory.AUTO;
import static com.policytrace.ChangeStory.LIQUOR;
import static com.policytrace.ChangeStory.account;
import static com.policytrace.ChangeStory.dateBody;
import static com.policytrace.ChangeStory.text;
import static com.policytrace.DatabaseLocks.waitUntilBlocked;
import static com.policytrace.Story.body;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.ChangeStory;
import com.policytrace.InJuly2026;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.payment.PaymentGateway.PageState;

import tools.jackson.databind.JsonNode;

/** SPEC 4.4: the date of an added coverage was wrong. The main cover costs $7,300.00 a year here. */
@InJuly2026
class DateCorrectionApiTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@Autowired
	RecordingSettlement settlement;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transaction;

	@AfterEach
	void everythingWorksAgain() {
		stripe.reset();
		docusign.reset();
		settlement.reset();
	}

	/** The live debrief. */
	@Test
	void theDebriefScenario() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		assertThat(ok(story.previewAdd(AUTO, "2026-06-15"))).isEqualTo(Story.JSON.readTree("""
				{ "code": "HIRED_AUTO", "name": "Hired and non-owned auto", "annualPrice": "1825.00",
				  "effectiveDate": "2026-06-15", "charge": "1000.00",
				  "formula": "$1,825.00 x 200 / 365 days = $1,000.00", "amountDueAfter": "1000.00",
				  "creditAfter": "0.00" }
				"""));
		story.added(AUTO, "2026-06-15").allPaid();
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
		JsonNode before = story.page();

		assertThat(ok(story.previewDate(AUTO, "2026-06-08"))).isEqualTo(Story.JSON.readTree("""
				{ "coverageName": "Hired and non-owned auto",
				  "oldCharge": "1000.00", "oldFormula": "$1,825.00 x 200 / 365 days = $1,000.00",
				  "newCharge": "1035.00", "newFormula": "$1,825.00 x 207 / 365 days = $1,035.00",
				  "openBefore": "0.00", "difference": "35.00", "cancellationCreditChange": "0.00",
				  "cancellationFeeChange": "0.00", "amountDueAfter": "35.00", "creditAfter": "0.00",
				  "sentence": "Your Hired and non-owned auto coverage started Jun 8, 2026, not Jun 15, 2026. That is 7 more days: $35.00 more.",
				  "basePriceFormula": null }
				"""));
		assertThat(story.page()).as("a preview changes nothing").isEqualTo(before);

		JsonNode page = ok(story.correctDate(AUTO, story.version(), "2026-06-08"));

		assertThat(page).isEqualTo(story.page()).isEqualTo(ok(story.customer.get("/api/policies/" + story.policyId)));
		assertThat(account(page)).isEqualTo("due 35.00, credit 0.00, in progress 0.00");
		assertThat(page.get("version").longValue()).isEqualTo(before.get("version").longValue() + 1);
		assertThat(text(story.coverage(AUTO), "effectiveDate")).isEqualTo("2026-06-08");
		assertThat(page.get("corrections").toString()).isEqualTo("[{\"recordedOn\":\"2026-07-06\",\"sentence\":"
				+ "\"Your Hired and non-owned auto coverage started Jun 8, 2026, not Jun 15, 2026. "
				+ "That is 7 more days: $35.00 more.\"}]");
		JsonNode document = page.get("documents").get(0);
		assertThat(text(document, "type")).isEqualTo("CORRECTION");
		assertThat(text(document, "coverageName")).isEqualTo("Hired and non-owned auto");
		assertThat(document.get("signature").isNull()).isTrue();
		assertThat(jdbc.sql("""
				select v.reason || ': ' || v.effective_date || ' instead of ' || o.effective_date
				from coverage_versions v join coverage_versions o on o.id = v.replaces_id where v.coverage_id = ?
				""").param(story.id(AUTO)).query(String.class).list())
			.containsExactly("Wrong date entered: 2026-06-08 instead of 2026-06-15");

		assertThat(lines(story)).containsExactly("PREMIUM General liability 7300.00 = 7300.00",
				"PAYMENT Payment, Visa ending in 4242 -7300.00 = 0.00",
				"ENDORSEMENT Hired and non-owned auto 1000.00 = 1000.00",
				"PAYMENT Payment, Visa ending in 4242 -1000.00 = 0.00",
				"REVERSAL Hired and non-owned auto -1000.00 = -1000.00",
				"REBILL Hired and non-owned auto 1035.00 = 35.00");
		assertThat(text(story.statement(), "balance")).isEqualTo("35.00");

		story.allPaid();
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
		assertThat(text(story.statement(), "balance")).isEqualTo("0.00");
		assertThat(text(story.page().get("payments").get(0), "amount")).isEqualTo("35.00");
	}

	/** Always the latest charge is reversed, never the first one. */
	@Test
	void correctedAgainAndBack() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15").allPaid();

		ok(story.correctDate(AUTO, story.version(), "2026-06-08"));
		assertThat(account(ok(story.correctDate(AUTO, story.version(), "2026-06-10"))))
			.isEqualTo("due 25.00, credit 0.00, in progress 0.00");
		JsonNode page = ok(story.correctDate(AUTO, story.version(), "2026-06-15"));

		assertThat(account(page)).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
		assertThat(lines(story)).endsWith("REVERSAL Hired and non-owned auto -1000.00 = -1000.00",
				"REBILL Hired and non-owned auto 1035.00 = 35.00", "REVERSAL Hired and non-owned auto -1035.00 = -1000.00",
				"REBILL Hired and non-owned auto 1025.00 = 25.00", "REVERSAL Hired and non-owned auto -1025.00 = -1000.00",
				"REBILL Hired and non-owned auto 1000.00 = 0.00");
		assertThat(page.get("corrections")).extracting(each -> text(each, "sentence"))
			.containsExactly(
					"Your Hired and non-owned auto coverage started Jun 15, 2026, not Jun 10, 2026. That is 5 fewer days: $25.00 less.",
					"Your Hired and non-owned auto coverage started Jun 10, 2026, not Jun 8, 2026. That is 2 fewer days: $10.00 less.",
					"Your Hired and non-owned auto coverage started Jun 8, 2026, not Jun 15, 2026. That is 7 more days: $35.00 more.");
	}

	@Test
	void anUnpaidChargeIsReplacedByTheRightOne() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15");
		assertThat(story.account()).isEqualTo("due 1000.00, credit 0.00, in progress 0.00");

		assertThat(account(ok(story.correctDate(AUTO, story.version(), "2026-06-08"))))
			.isEqualTo("due 1035.00, credit 0.00, in progress 0.00");
		story.allPaid();
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
	}

	/** Paid, and the right charge is lower: the credit lowers the next bill by itself. */
	@Test
	void aLowerChargeLeavesACreditForTheNextBill() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15").allPaid();
		JsonNode preview = ok(story.previewDate(AUTO, "2026-06-20"));
		assertThat(text(preview, "difference")).isEqualTo("-25.00");
		assertThat(text(preview, "creditAfter")).isEqualTo("25.00");
		assertThat(text(preview, "amountDueAfter")).isEqualTo("0.00");

		assertThat(account(ok(story.correctDate(AUTO, story.version(), "2026-06-20"))))
			.isEqualTo("due 0.00, credit 25.00, in progress 0.00");
		assertThat(error(story.pay(story.customer), 409, "NOT_POSSIBLE_NOW")).isEqualTo("There is nothing to pay.");

		assertThat(text(ok(story.previewAdd(LIQUOR, "2026-06-15")), "amountDueAfter")).isEqualTo("632.53");
		story.added(LIQUOR, "2026-06-15");
		assertThat(story.account()).as("$657.53 minus the credit").isEqualTo("due 632.53, credit 0.00, in progress 0.00");
	}

	/** An add-on from issue has a PREMIUM entry. It can be corrected before the first payment too. */
	@Test
	void anAddOnFromIssueCanBeCorrectedBeforeItIsPaid() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026(AUTO);
		assertThat(error(story.correctDate(AUTO, 0, "2026-06-15"), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This policy is not signed yet. Withdraw it and issue it again.");
		story.signed(docusign);

		JsonNode page = ok(story.correctDate(AUTO, 1, "2026-06-15"));

		assertThat(account(page)).isEqualTo("due 8300.00, credit 0.00, in progress 0.00");
		assertThat(text(page, "status")).isEqualTo("AWAITING_PAYMENT");
		story.allPaid();
		assertThat(story.status()).isEqualTo("ACTIVE");
	}

	@Test
	void anOpenPaymentPageIsClosedAndTheCustomerPaysTheNewAmount() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15");
		long payment = story.pressPay();
		assertThat(text(ok(story.previewDate(AUTO, "2026-06-08")), "amountDueAfter")).isEqualTo("1035.00");
		assertThat(stripe.state(FakeStripe.sessionOf(payment)).status()).as("a preview leaves the page open")
			.isEqualTo(PageState.Status.OPEN);

		JsonNode page = ok(story.correctDate(AUTO, story.version(), "2026-06-08"));

		assertThat(stripe.state(FakeStripe.sessionOf(payment)).status()).isEqualTo(PageState.Status.CLOSED);
		assertThat(text(page.get("payments").get(0), "status")).isEqualTo("CLOSED");
		assertThat(text(page.get("payments").get(0), "reason")).isEqualTo("Your amount changed. Please pay again.");
		assertThat(account(page)).isEqualTo("due 1035.00, credit 0.00, in progress 0.00");
	}

	/** SPEC 9, rule 3. The customer paid at Stripe, but we have not heard of it. */
	@Test
	void aCustomerWhoWasFasterHasPaidAndOwesOnlyTheDifference() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15");
		stripe.customerPays(FakeStripe.sessionOf(story.pressPay()), FakeStripe.VISA);

		JsonNode page = ok(story.correctDate(AUTO, story.version(), "2026-06-08"));

		assertThat(text(page.get("payments").get(0), "status")).isEqualTo("SUCCEEDED");
		assertThat(account(page)).isEqualTo("due 35.00, credit 0.00, in progress 0.00");
	}

	/** The first payment makes the policy active, which is a new version. That is not someone else's change. */
	@Test
	void theFirstPaymentCanAlsoBeFaster() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026(AUTO);
		story.signed(docusign);
		stripe.customerPays(FakeStripe.sessionOf(story.pressPay()), FakeStripe.VISA);

		JsonNode page = ok(story.correctDate(AUTO, 1, "2026-06-15"));

		assertThat(text(page, "status")).isEqualTo("ACTIVE");
		assertThat(page.get("version").longValue()).isEqualTo(3);
		assertThat(account(page)).isEqualTo("due 0.00, credit 825.00, in progress 0.00");
	}

	/** SPEC 9, rule 4. */
	@Test
	void whenStripeDoesNotAnswerNothingChanges() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15");
		story.pressPay();
		JsonNode before = story.page();
		stripe.setDown(true);

		error(story.correctDate(AUTO, story.version(), "2026-06-08"), 502, "STRIPE_UNAVAILABLE");

		assertThat(story.page()).isEqualTo(before);
	}

	@Test
	void twoBrokersAtTheSameMoment() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15").allPaid();
		long version = story.version();
		String path = story.datePath(AUTO);

		List<CompletableFuture<HttpResponse<String>>> both = transaction.execute(status -> {
			jdbc.sql("select id from policies where id = ? for no key update").param(story.policyId).query(Long.class).single();
			List<CompletableFuture<HttpResponse<String>>> started = Stream.of("2026-06-08", "2026-06-20")
				.map(date -> {
					TestBrowser broker = new TestBrowser(story.broker);
					return CompletableFuture.supplyAsync(() -> broker.post(path, dateBody(version, date), key()));
				})
				.toList();
			waitUntilBlocked(jdbc, 2);
			return started;
		});

		assertThat(both).extracting(each -> each.join().statusCode()).containsExactlyInAnyOrder(200, 409);
		both.stream().map(CompletableFuture::join).filter(each -> each.statusCode() == 409).forEach(
				loser -> error(loser, 409, "POLICY_CHANGED"));
		assertThat(lines(story)).filteredOn(line -> line.startsWith("REVERSAL")).hasSize(1);
		assertThat(story.version()).isEqualTo(version + 1);
	}

	@Test
	void repeatingTheSameRequestGivesTheFirstAnswer() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15").allPaid();
		String[] key = key();
		String body = dateBody(story.version(), "2026-06-08");

		JsonNode first = ok(story.broker.post(story.datePath(AUTO), body, key));

		assertThat(ok(story.broker.post(story.datePath(AUTO), body, key))).isEqualTo(first);
		assertThat(story.account()).isEqualTo("due 35.00, credit 0.00, in progress 0.00");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"2026-06-15 | The coverage already starts on this day.",
			"2025-12-31 | Choose a date from Jan 1, 2026 to Dec 31, 2026.",
			"2027-01-01 | Choose a date from Jan 1, 2026 to Dec 31, 2026." })
	void aWrongDateIsNamed(String date, String message) {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15");
		JsonNode before = story.page();

		for (HttpResponse<String> answer : List.of(story.previewDate(AUTO, date),
				story.correctDate(AUTO, story.version(), date))) {
			assertThat(body(answer, 400).get("fields").toString())
				.isEqualTo("{\"effectiveDate\":\"" + message + "\"}");
		}
		assertThat(story.page()).isEqualTo(before);
	}

	/** Refused before Stripe is asked, so the customer's page stays open. */
	@Test
	void whatCannotBeCorrectedIsRefused() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15");
		long payment = story.pressPay();
		long version = story.version();

		error(story.correctDate(AUTO, version - 1, "2026-06-08"), 409, "POLICY_CHANGED");
		assertThat(error(story.correctDate("GENERAL_LIABILITY", version, "2026-06-08"), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("The general liability coverage always starts with the policy.");
		error(story.broker.post(story.datePath(AUTO), dateBody(version, "2026-06-08")), 400, "IDEMPOTENCY_KEY_MISSING");
		assertThat(body(story.broker.post(story.datePath(AUTO), "{}", key()), 400).get("fields").propertyNames())
			.containsExactlyInAnyOrder("version", "effectiveDate", "reason");

		Story.created(story.add(version, LIQUOR, "2026-06-15"));
		assertThat(error(story.correctDate(LIQUOR, version + 1, "2026-06-08"), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This coverage is not signed yet. Withdraw it and add it with the right date.");
		ok(story.withdrawCoverage(LIQUOR, version + 1));
		assertThat(error(story.correctDate(LIQUOR, version + 2, "2026-06-08"), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This coverage was withdrawn.");
		assertThat(stripe.state(FakeStripe.sessionOf(payment)).status()).isEqualTo(PageState.Status.OPEN);
	}

	/** Refunds and a cancelled policy's numbers are put right by the settlement, in the same transaction. */
	@Test
	void theSettlementIsAskedBeforeAndAfterTheChange() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		settlement.reset();
		story.added(AUTO, "2026-06-15");
		assertThat(settlement.calls()).as("signing the added coverage").containsExactly(
				"before: SIGNED, versions 2, entries 1, documents 2", "after: SIGNED, versions 2, entries 2, documents 2");
		settlement.reset();

		ok(story.correctDate(AUTO, story.version(), "2026-06-08"));

		assertThat(settlement.calls()).containsExactly("before: DATE_CORRECTED, versions 2, entries 2, documents 2",
				"after: DATE_CORRECTED, versions 3, entries 4, documents 3");
	}

	@Test
	void whileARefundIsBeingSentNothingCanBeCorrected() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15");
		JsonNode before = story.page();
		settlement.refundIsBeingSent();

		for (HttpResponse<String> answer : List.of(story.previewDate(AUTO, "2026-06-08"),
				story.correctDate(AUTO, story.version(), "2026-06-08"))) {
			assertThat(error(answer, 409, "NOT_POSSIBLE_NOW"))
				.isEqualTo("A refund is being sent right now. Please try again when it has finished.");
		}
		assertThat(story.page()).isEqualTo(before);
	}

	/** The money of the cancellation has already gone back. CorrectionSettlesEverythingTest has the other cases. */
	@Test
	void onACancelledPolicyTheDateMustBeBeforeTheCancellation() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15").allPaid();
		JsonNode cancelled = ok(story.broker.post("/api/policies/" + story.policyId + "/cancellation",
				"{\"version\":" + story.version()
						+ ",\"cancelledOn\":\"2026-07-01\",\"cancelledBy\":\"INSURER\",\"reason\":\"Test\"}",
				Story.key()));
		ok(story.customer.post("/api/refunds/" + cancelled.get("refunds").get(0).get("id") + "/confirm",
				"{\"cardId\":\"" + cancelled.get("payments").get(1).get("id") + "\"}", Story.key()));

		assertThat(body(story.correctDate(AUTO, story.version(), "2026-07-01"), 400).get("fields").toString())
			.isEqualTo("{\"effectiveDate\":\"Choose a date before the cancellation on Jul 1, 2026.\"}");
		settlement.reset();
		JsonNode page = ok(story.correctDate(AUTO, story.version(), "2026-06-08"));

		assertThat(text(page, "status")).isEqualTo("CANCELLED");
		assertThat(account(page)).isEqualTo("due 35.00, credit 0.00, in progress 0.00");
		assertThat(settlement.calls()).hasSize(2);
	}

	@Test
	void theCorrectionDocumentShowsBothChargesAndTheReason() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15");
		ok(story.correctDate(AUTO, story.version(), "2026-06-14"));

		String html = text(ok(story.customer.get("/api/policies/" + story.policyId + "/documents")).get(0), "content");

		assertThat(html).contains(
				"Your Hired and non-owned auto coverage started Jun 14, 2026, not Jun 15, 2026. That is 1 more day: $5.00 more.",
				"Wrong date entered", "$1,825.00 x 200 / 365 days = $1,000.00",
				"$1,825.00 x 201 / 365 days = $1,005.00")
			.doesNotContain("/sign-here/");
	}

	private static List<String> lines(ChangeStory story) {
		return story.statement().get("lines").valueStream().map(line -> {
			String what = line.get("type").isNull() ? text(line, "kind") : text(line, "type");
			return what + " " + text(line, "title") + " " + text(line, "amount") + " = " + text(line, "balance");
		}).toList();
	}

}
