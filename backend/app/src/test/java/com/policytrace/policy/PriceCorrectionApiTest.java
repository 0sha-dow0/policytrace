package com.policytrace.policy;

import static com.policytrace.ChangeStory.AUTO;
import static com.policytrace.ChangeStory.account;
import static com.policytrace.ChangeStory.text;
import static com.policytrace.Story.body;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.ChangeStory;
import com.policytrace.InJuly2026;
import com.policytrace.Story;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.payment.PaymentGateway.PageState;

import tools.jackson.databind.JsonNode;

/** SPEC 4.4, rule 5: the sales, the business type or the limit were wrong. The customer starts as a restaurant. */
@InJuly2026
class PriceCorrectionApiTest {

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

	@AfterEach
	void reset() {
		settlement.reset();
	}

	@Test
	void theBusinessTypeAndThenTheSales() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		JsonNode page = ok(story.correctPrice(2, "businessType", "BAKERY"));
		assertThat(account(page)).isEqualTo("due 0.00, credit 3650.00, in progress 0.00");
		assertThat(text(page.get("corrections").get(0), "sentence")).isEqualTo("Your business type is bakery, not "
				+ "restaurant. That makes your yearly premium $3,650.00, not $7,300.00: $3,650.00 less.");

		assertThat(ok(story.previewPrice("annualSales", "600000"))).isEqualTo(Story.JSON.readTree("""
				{ "coverageName": "General liability",
				  "oldCharge": "3650.00", "oldFormula": "$3,650.00 x 365 / 365 days = $3,650.00",
				  "newCharge": "4380.00", "newFormula": "$4,380.00 x 365 / 365 days = $4,380.00",
				  "openBefore": "-3650.00", "difference": "730.00", "cancellationCreditChange": "0.00",
				  "cancellationFeeChange": "0.00", "amountDueAfter": "0.00", "creditAfter": "2920.00",
				  "sentence": "Your yearly sales are $600,000.00, not $500,000.00. That makes your yearly premium $4,380.00, not $3,650.00: $730.00 more.",
				  "basePriceFormula": "$600,000.00 / 1,000 x $7.30 x 1.0 = $4,380.00" }
				"""));
		assertThat(story.page()).as("a preview changes nothing").isEqualTo(page);
		assertThat(customer(story)).isEqualTo("BAKERY 500000.00");

		page = ok(story.correctPrice(3, "annualSales", "600000"));

		assertThat(page).isEqualTo(story.page());
		assertThat(page.get("version").longValue()).isEqualTo(4);
		assertThat(account(page)).isEqualTo("due 0.00, credit 2920.00, in progress 0.00");
		assertThat(text(page, "basePriceFormula")).isEqualTo("$600,000.00 / 1,000 x $7.30 x 1.0 = $4,380.00");
		assertThat(text(page, "annualTotal")).isEqualTo("4380.00");
		assertThat(text(page.get("coverages").get(0), "annualPrice")).isEqualTo("4380.00");
		assertThat(text(page.get("coverages").get(0), "effectiveDate")).isEqualTo("2026-01-01");
		assertThat(text(page.get("documents").get(0), "type")).isEqualTo("CORRECTION");
		assertThat(page.get("openLines")).extracting(line -> text(line, "type") + " " + text(line, "amount"))
			.containsExactly("REVERSAL -7300.00", "REBILL 3650.00", "REVERSAL -3650.00", "REBILL 4380.00");
		assertThat(customer(story)).as("the next policy starts right").isEqualTo("BAKERY 600000.00");
		assertThat(jdbc.sql("""
				select details ->> 'annualSales' from policy_events
				where policy_id = ? and type = 'PRICE_CORRECTED' order by id desc limit 1
				""").param(story.policyId).query(String.class).single()).contains("\"500000.00\"", "\"600000.00\"");
	}

	@Test
	void everythingAtOnceBeforeTheFirstPayment() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();
		story.signed(docusign);
		long payment = story.pressPay();

		JsonNode page = ok(story.correctPrice(1, "annualSales", "1000000.00", "businessType", "SHOP", "limit",
				"TWO_MILLION"));

		assertThat(stripe.state(FakeStripe.sessionOf(payment)).status()).isEqualTo(PageState.Status.CLOSED);
		assertThat(text(page, "status")).isEqualTo("AWAITING_PAYMENT");
		assertThat(text(page, "limitAmount")).isEqualTo("2000000.00");
		assertThat(account(page)).isEqualTo("due 4380.00, credit 0.00, in progress 0.00");
		assertThat(text(page.get("corrections").get(0), "sentence")).isEqualTo("Your yearly sales are $1,000,000.00, "
				+ "not $500,000.00. Your business type is shop, not restaurant. Your coverage limit is $2,000,000.00, "
				+ "not $1,000,000.00. That makes your yearly premium $4,380.00, not $7,300.00: $2,920.00 less.");
	}

	/** Our rates changed after this policy was issued. Correcting something else must not bring in the new ones. */
	@Test
	void theSavedRateAndFactorStayUnlessExactlyThatInputWasWrong() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		jdbc.sql("update policies set rate_per_thousand = 10.00, limit_factor = 1.1, base_annual_price = 5500.00"
				+ " where id = ?").param(story.policyId).update();
		jdbc.sql("update coverages set annual_price = 5500.00 where policy_id = ?").param(story.policyId).update();

		assertThat(formula(story, "annualSales", "600000.00"))
			.isEqualTo("$600,000.00 / 1,000 x $10.00 x 1.1 = $6,600.00");
		assertThat(formula(story, "limit", "TWO_MILLION")).isEqualTo("$500,000.00 / 1,000 x $10.00 x 1.2 = $6,000.00");
		assertThat(formula(story, "businessType", "SHOP")).isEqualTo("$500,000.00 / 1,000 x $3.65 x 1.1 = $2,007.50");
		assertThat(formula(story, "businessType", "SHOP", "limit", "ONE_MILLION")).as("the limit was right")
			.isEqualTo("$500,000.00 / 1,000 x $3.65 x 1.1 = $2,007.50");
	}

	/** $14.60 for each $1,000: 30 cents of sales are less than half a cent. */
	@Test
	void whenThePriceStaysTheSameOnlyTheInputsChange() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();
		story.signed(docusign);
		long payment = story.pressPay();
		settlement.reset();

		JsonNode page = ok(story.correctPrice(1, "annualSales", "500000.30"));

		assertThat(page.get("version").longValue()).isEqualTo(2);
		assertThat(text(page, "basePriceFormula")).isEqualTo("$500,000.30 / 1,000 x $14.60 x 1.0 = $7,300.00");
		assertThat(text(page.get("corrections").get(0), "sentence")).isEqualTo(
				"Your yearly sales are $500,000.30, not $500,000.00. Your yearly premium stays $7,300.00.");
		assertThat(text(page.get("documents").get(0), "type")).isEqualTo("CORRECTION");
		assertThat(story.statement().get("lines")).hasSize(1);
		assertThat(stripe.state(FakeStripe.sessionOf(payment)).status()).isEqualTo(PageState.Status.OPEN);
		assertThat(settlement.calls()).isEmpty();
	}

	/** SPEC 4.3: Stripe takes nothing under $0.50, so it waits for the next payment. */
	@Test
	void threeCentsAreTooSmallToPay() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();

		JsonNode page = ok(story.correctPrice(2, "annualSales", "500002.00"));

		assertThat(page.get("account").toString()).isEqualTo(
				"{\"amountDue\":\"0.03\",\"credit\":\"0.00\",\"inProgress\":\"0.00\",\"tooSmallToPay\":true}");
		assertThat(error(story.pay(story.customer), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This amount is too small to pay by card. It is added to your next payment.");
		assertThat(story.page().get("payments")).hasSize(1);

		story.added(AUTO, "2026-06-15").allPaid();
		assertThat(text(story.page().get("payments").get(0), "amount")).isEqualTo("1000.03");
	}

	/** Only what was wrong on this policy is changed on the customer, and their other policies stay as they are. */
	@Test
	void otherPoliciesOfTheCustomerDoNotChange() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		long first = story.policyId;
		ok(story.correctPrice(2, "annualSales", "600000.00"));
		story.active();
		JsonNode second = story.page();
		assertThat(text(second, "annualTotal")).isEqualTo("8760.00");
		story.policyId = first;

		ok(story.correctPrice(3, "annualSales", "700000.00"));
		assertThat(customer(story)).isEqualTo("RESTAURANT 700000.00");
		ok(story.correctPrice(4, "limit", "TWO_MILLION"));
		assertThat(customer(story)).as("the limit says nothing about the customer").isEqualTo("RESTAURANT 700000.00");

		story.policyId = second.get("id").longValue();
		assertThat(story.page()).isEqualTo(second);
	}

	@Test
	void whatCannotBeCorrectedIsRefused() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();
		assertThat(error(story.correctPrice(0, "annualSales", "600000.00"), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This policy is not signed yet. Withdraw it and issue it again.");
		story.signed(docusign).paid(stripe);

		error(story.correctPrice(1, "annualSales", "600000.00"), 409, "POLICY_CHANGED");
		assertThat(body(story.broker.post("/api/policies/" + story.policyId + "/price-corrections", "{}", key()), 400)
			.get("fields")
			.propertyNames()).containsExactlyInAnyOrder("version", "reason");
		assertThat(story.version()).isEqualTo(2);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"annualSales | 500000.00 | annualSales | Change the yearly sales, the business type or the limit.",
			"businessType | RESTAURANT | annualSales | Change the yearly sales, the business type or the limit.",
			"annualSales | 1.00 | annualSales | These sales are too low to price.",
			"annualSales | 0.00 | annualSales | The sales amount must be above zero.",
			"annualSales | lots | annualSales | Enter an amount such as 500000.00.",
			"limit | HUGE | limit | This value is not valid." })
	void aWrongValueIsNamed(String name, String value, String field, String message) {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();

		for (var answer : List.of(story.previewPrice(name, value), story.correctPrice(2, name, value))) {
			assertThat(body(answer, 400).get("fields").toString())
				.isEqualTo("{\"" + field + "\":\"" + message + "\"}");
		}
		assertThat(story.version()).isEqualTo(2);
	}

	private static String formula(ChangeStory story, String... values) {
		return text(ok(story.previewPrice(values)), "basePriceFormula");
	}

	private static String customer(ChangeStory story) {
		return ok(story.broker.get("/api/customers")).valueStream()
			.filter(customer -> customer.get("id").longValue() == story.customerId)
			.map(customer -> text(customer, "businessType") + " " + text(customer, "annualSales"))
			.findFirst()
			.orElseThrow();
	}

}
