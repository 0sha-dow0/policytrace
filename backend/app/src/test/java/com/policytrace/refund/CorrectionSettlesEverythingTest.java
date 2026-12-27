package com.policytrace.refund;

import static com.policytrace.ChangeStory.AUTO;
import static com.policytrace.ChangeStory.LIQUOR;
import static com.policytrace.ChangeStory.text;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static com.policytrace.fake.FakeStripe.MASTERCARD;
import static com.policytrace.fake.FakeStripe.VISA;
import static com.policytrace.refund.RefundStory.JUN_15;
import static com.policytrace.refund.RefundStory.JUN_8;
import static com.policytrace.refund.RefundStory.OCT_1;
import static com.policytrace.refund.RefundStory.day;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import com.policytrace.InJuly2026;
import com.policytrace.fake.FakeStripe;
import com.policytrace.payment.PaymentGateway.RefundState;

/**
 * A correction puts everything right that depends on the charge: every row of the table in SPEC 4.4, rule 7, and
 * SPEC 4.7. Each correction and cancellation is previewed first, and the result must be what the preview said.
 * After each, the statement must add up.
 */
@InJuly2026
class CorrectionSettlesEverythingTest {

	static final String NOTHING_LEFT = "due 0.00, credit 0.00, in progress 0.00";

	static final int FEB_1 = 31;

	static final int MAR_1 = 59;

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

	// The charge is not paid yet

	@Test
	void notPaidYetTheCustomerOwesTheRightAmount() {
		story.addHiredAuto(JUN_15);

		correctDate(JUN_8);

		assertThat(story.account()).isEqualTo("due 1035.00, credit 0.00, in progress 0.00");
		story.payWith(MASTERCARD);
		assertThat(story.account()).isEqualTo(NOTHING_LEFT);
	}

	// The charge is paid, and the right one is higher

	@Test
	void paidAndHigherOnlyTheDifferenceIsDue() {
		paidAddOnFrom(JUN_15);

		correctDate(JUN_8);

		assertThat(story.account()).isEqualTo("due 35.00, credit 0.00, in progress 0.00");
		story.payWith(MASTERCARD);
		assertThat(story.account()).isEqualTo(NOTHING_LEFT);
	}

	// The charge is paid, and the right one is lower

	@Test
	void paidAndLowerTheCreditReducesTheNextBill() {
		paidAddOnFrom(JUN_8);

		correctDate(JUN_15);
		assertThat(story.account()).isEqualTo("due 0.00, credit 35.00, in progress 0.00");
		story.added(LIQUOR, day(JUN_15));

		assertThat(story.account()).as("657.53 - 35.00").isEqualTo("due 622.53, credit 0.00, in progress 0.00");
	}

	@Test
	void paidAndLowerTheBrokerCanRefundTheCredit() {
		paidAddOnFrom(JUN_8);
		correctDate(JUN_15);

		ok(story.approveCredit());
		story.confirm(MASTERCARD);

		assertThat(story.refundInWords()).isEqualTo("SUCCEEDED 35.00 [4444 SUCCEEDED 35.00]");
		assertThat(story.account()).isEqualTo(NOTHING_LEFT);
		assertTheStatementAddsUp();
	}

	// A payment page is open

	@Test
	void anOpenPageIsClosedAndTheCustomerPaysTheNewAmount() {
		story.addHiredAuto(JUN_15);
		long old = story.pressPay();

		correctDate(JUN_8);

		assertThat(text(story.payment(old), "status")).isEqualTo("CLOSED");
		assertThat(text(story.payment(story.payWith(MASTERCARD)), "amount")).isEqualTo("1035.00");
		assertThat(story.account()).isEqualTo(NOTHING_LEFT);
	}

	/** We only learn of the payment while correcting, so no preview could know it. */
	@Test
	void aCustomerWhoWasFasterOwesOrGetsTheDifference() {
		story.addHiredAuto(JUN_15);
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), MASTERCARD);

		story.correctDate(JUN_8);

		assertThat(text(story.payment(payment), "status")).isEqualTo("SUCCEEDED");
		assertThat(story.account()).isEqualTo("due 35.00, credit 0.00, in progress 0.00");
		payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), MASTERCARD);

		story.correctDate(JUN_15);

		assertThat(story.account()).isEqualTo("due 0.00, credit 35.00, in progress 0.00");
		assertTheStatementAddsUp();
	}

	// A refund waits for a card

	@Test
	void aWaitingRefundIsClosedAndCalculatedAgain() {
		paidAddOnFrom(JUN_8);
		correctDate(JUN_15);
		ok(story.approveCredit());

		correctDate(JUN_15 - 1);

		assertThat(refunds()).isEqualTo("[WAITING_FOR_CARD 30.00, CLOSED 35.00]");
		assertThat(story.account()).isEqualTo("due 0.00, credit 0.00, in progress -30.00");

		correctDate(JUN_8 - 1);

		assertThat(refunds()).as("now the customer owes").isEqualTo("[CLOSED 30.00, CLOSED 35.00]");
		assertThat(story.account()).isEqualTo("due 5.00, credit 0.00, in progress 0.00");
	}

	// A refund was already sent

	@Test
	void aRefundThatWasSentStaysAndCounts() {
		paidAddOnFrom(JUN_8);
		correctDate(JUN_15);
		ok(story.approveCredit());
		story.confirm(VISA);

		correctDate(JUN_8);

		assertThat(refunds()).isEqualTo("[SUCCEEDED 35.00]");
		assertThat(story.account()).isEqualTo("due 35.00, credit 0.00, in progress 0.00");
	}

	/** Neither the preview nor the correction may change what is being sent. */
	@Test
	void whileMoneyIsBeingSentNothingIsCorrected() {
		paidAddOnFrom(JUN_15);
		cancel(OCT_1, "CUSTOMER");
		stripe.refundsGo(part -> RefundState.Status.PROCESSING);
		story.confirm(VISA);
		JsonNode before = story.page();

		assertThat(error(story.previewDate(AUTO, day(JUN_8)), 409, "NOT_POSSIBLE_NOW")).isEqualTo(RefundTest.BEING_SENT);
		assertThat(error(story.tryToCorrectDate(JUN_8), 409, "NOT_POSSIBLE_NOW")).isEqualTo(RefundTest.BEING_SENT);
		assertThat(error(story.correctPrice(story.version(), "annualSales", "500000.00"), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo(RefundTest.BEING_SENT);

		assertThat(story.page()).isEqualTo(before);
	}

	// The policy is cancelled

	/** The case of SPEC 4.7: the add-on seemed not to have started, but it had. */
	@Test
	void onACancelledPolicyTheCreditAndTheFeeAreCalculatedAgain() {
		paidAddOnFrom(JUN_15);
		cancel(MAR_1, "CUSTOMER");
		assertThat(story.entriesAfter(2)).containsExactly("CANCELLATION_CREDIT -3060.00", "CANCELLATION_CREDIT -1000.00",
				"EARLY_CANCELLATION_FEE 306.00");
		assertThat(refunds()).isEqualTo("[WAITING_FOR_CARD 3754.00]");

		JsonNode page = correctDate(FEB_1);

		assertThat(story.entriesAfter(5)).as("the main credit did not change").containsExactly("REVERSAL -1000.00",
				"REBILL 1670.00", "REVERSAL 1000.00", "CANCELLATION_CREDIT -1530.00", "REVERSAL -306.00",
				"EARLY_CANCELLATION_FEE 459.00");
		assertThat(refunds()).isEqualTo("[WAITING_FOR_CARD 3461.00, CLOSED 3754.00]");
		assertThat(page.get("refunds").get(0).get("amount").stringValue()).as("also on the page").isEqualTo("3461.00");
		assertThat(page.get("cancellation").toString())
			.isEqualTo("{\"cancelledOn\":\"2026-03-01\",\"cancelledBy\":\"CUSTOMER\",\"reason\":\"Business closed.\"}");
		story.confirm(VISA);
		assertThat(story.account()).isEqualTo(NOTHING_LEFT);
		assertTheStatementAddsUp();
	}

	/**
	 * The same after the money went back, to both cards because it is more than either paid. It stays there, and the
	 * customer owes $3,754.00 - $3,461.00.
	 */
	@Test
	void afterTheRefundWasSentTheCustomerOwesTheDifference() {
		paidAddOnFrom(JUN_15);
		cancel(MAR_1, "CUSTOMER");
		story.confirmSplit();
		JsonNode preview = ok(story.previewDate(AUTO, day(FEB_1)));
		assertThat(List.of(text(preview, "openBefore"), text(preview, "difference"),
				text(preview, "cancellationCreditChange"), text(preview, "cancellationFeeChange"),
				text(preview, "amountDueAfter")))
			.containsExactly("0.00", "670.00", "-530.00", "153.00", "293.00");

		correctDate(FEB_1);

		assertThat(refunds()).isEqualTo("[SUCCEEDED 3754.00]");
		assertThat(story.account()).isEqualTo("due 293.00, credit 0.00, in progress 0.00");
		story.payWith(MASTERCARD);
		assertThat(story.account()).isEqualTo(NOTHING_LEFT);
	}

	/** The unused days start on the cancellation date either way. */
	@Test
	void aCorrectionThatChangesNoUnusedDayOnlyChangesTheCharge() {
		paidAddOnFrom(JUN_15);
		cancel(OCT_1, "CUSTOMER");
		int before = story.entries();

		correctDate(JUN_8);

		assertThat(story.entriesAfter(before)).containsExactly("REVERSAL -1000.00", "REBILL 1035.00");
		assertThat(refunds()).isEqualTo("[WAITING_FOR_CARD 1207.00, CLOSED 1242.00]");
	}

	/** There is no next bill, so what the customer gets back becomes a refund by itself. */
	@Test
	void aNewCreditOnACancelledPolicyBecomesARefund() {
		paidAddOnFrom(JUN_8);
		cancel(OCT_1, "CUSTOMER");
		story.confirm(VISA);

		correctDate(JUN_15);

		assertThat(refunds()).isEqualTo("[WAITING_FOR_CARD 35.00, SUCCEEDED 1242.00]");
	}

	@Test
	void correctingTwiceAlwaysReplacesTheLatest() {
		paidAddOnFrom(JUN_15);
		cancel(MAR_1, "CUSTOMER");
		correctDate(FEB_1);
		int before = story.entries();

		correctDate(FEB_1 - 1);

		assertThat(story.entriesAfter(before)).as("one more day, already used")
			.containsExactly("REVERSAL -1670.00", "REBILL 1675.00");
		assertThat(refunds()).isEqualTo("[WAITING_FOR_CARD 3456.00, CLOSED 3461.00, CLOSED 3754.00]");
	}

	/** Twice the sales, twice the price: $7,300.00 a year. The add-on's credit stays. */
	@Test
	void aPriceCorrectionOnACancelledPolicyChangesTheMainCreditAndTheFee() {
		paidAddOnFrom(JUN_15);
		cancel(OCT_1, "CUSTOMER");
		int before = story.entries();

		correctSales("500000.00");

		assertThat(story.entriesAfter(before)).containsExactly("REVERSAL -3650.00", "REBILL 7300.00", "REVERSAL 920.00",
				"CANCELLATION_CREDIT -1840.00", "REVERSAL -138.00", "EARLY_CANCELLATION_FEE 230.00");
		assertThat(refunds()).isEqualTo("[CLOSED 1242.00]");
		assertThat(story.account()).as("3650.00 - 920.00 + 92.00 - 1242.00")
			.isEqualTo("due 1580.00, credit 0.00, in progress 0.00");
	}

	/** Half the sales: more goes back than before. */
	@Test
	void aLowerPriceOnACancelledPolicyMakesTheRefundLarger() {
		paidAddOnFrom(JUN_15);
		cancel(OCT_1, "INSURER");

		correctSales("125000.00");

		assertThat(refunds()).as("1380.00 + 1825.00 - 460.00").isEqualTo("[WAITING_FOR_CARD 2745.00, CLOSED 1380.00]");
	}

	/** No money moved, so everything is asked for again in one new refund. */
	@Test
	void aFailedRefundIsReplacedByOneWithTheRightAmount() {
		paidAddOnFrom(JUN_15);
		cancel(OCT_1, "CUSTOMER");
		stripe.refundsGo(part -> RefundState.Status.FAILED);
		story.confirm(VISA);
		long failed = story.refund().id();
		stripe.reset();

		correctDate(JUN_8);

		assertThat(refunds()).isEqualTo("[WAITING_FOR_CARD 1207.00, FAILED 1242.00]");
		error(story.customer.post("/api/refunds/" + failed + "/retry", null, key()), 409, "NOT_POSSIBLE_NOW");
		story.confirm(VISA);
		assertThat(story.account()).isEqualTo(NOTHING_LEFT);
	}

	/** The $1,825.00 add-on, paid with a second card. */
	private void paidAddOnFrom(int day) {
		story.addHiredAuto(day);
		story.payWith(MASTERCARD);
	}

	private JsonNode correctDate(int day) {
		JsonNode before = story.page();
		JsonNode preview = ok(story.previewDate(AUTO, day(day)));
		assertThat(story.page()).as("a preview changes nothing").isEqualTo(before);
		JsonNode page = story.correctDate(day);
		assertResult(preview);
		return page;
	}

	private void correctSales(String annualSales) {
		JsonNode before = story.page();
		JsonNode preview = ok(story.previewPrice("annualSales", annualSales));
		assertThat(story.page()).as("a preview changes nothing").isEqualTo(before);
		ok(story.correctPrice(story.version(), "annualSales", annualSales));
		assertResult(preview);
	}

	private void assertResult(JsonNode preview) {
		BigDecimal balance = assertTheStatementAddsUp();
		assertThat(sumOfSteps(preview)).as("the steps in the preview add up").isEqualByComparingTo(balance);
		assertThat(new BigDecimal(text(preview, "amountDueAfter"))).as("due, as in the preview")
			.isEqualByComparingTo(balance.max(BigDecimal.ZERO));
		assertThat(new BigDecimal(text(preview, "creditAfter"))).as("credit, as in the preview")
			.isEqualByComparingTo(balance.negate().max(BigDecimal.ZERO));
	}

	/** What was open before, and each change to it. */
	static BigDecimal sumOfSteps(JsonNode preview) {
		return Stream.of("openBefore", "difference", "cancellationCreditChange", "cancellationFeeChange")
			.map(step -> new BigDecimal(text(preview, step)))
			.reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private void cancel(int day, String by) {
		JsonNode preview = story.preview(day, by);
		story.cancel(day, by);
		BigDecimal balance = assertTheStatementAddsUp();
		assertThat(text(preview, "result")).isEqualTo(balance.signum() < 0 ? "REFUND" : balance.signum() > 0 ? "DUE" : "NOTHING");
		assertThat(new BigDecimal(text(preview, "amount"))).as("as in the preview").isEqualByComparingTo(balance.abs());
	}

	/** Entries, payments and refunds together are the balance, and that is what the account says. */
	private BigDecimal assertTheStatementAddsUp() {
		JsonNode statement = story.statement();
		BigDecimal sum = statement.get("lines")
			.valueStream()
			.map(line -> new BigDecimal(text(line, "amount")))
			.reduce(BigDecimal.ZERO, BigDecimal::add);
		JsonNode account = story.page().get("account");
		assertThat(new BigDecimal(text(statement, "balance"))).isEqualByComparingTo(sum)
			.isEqualByComparingTo(new BigDecimal(text(account, "amountDue")).subtract(new BigDecimal(text(account, "credit")))
				.add(new BigDecimal(text(account, "inProgress"))));
		return sum;
	}

	/** Newest first. */
	private String refunds() {
		return story.refunds().stream().map(refund -> refund.status() + " " + refund.amount()).toList().toString();
	}

}
