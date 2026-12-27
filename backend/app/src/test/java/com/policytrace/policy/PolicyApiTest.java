package com.policytrace.policy;

import static com.policytrace.Story.body;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.BusinessClock;
import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.pricing.Term;

@IntegrationTest
class PolicyApiTest {

	@LocalServerPort
	int port;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	final LocalDate today = new BusinessClock().today();

	@Test
	void theQuoteIsExactlyAsInTheContract() {
		Story story = new Story(port);
		LocalDate end = Term.oneYearFrom(today).end();
		int days = Term.oneYearFrom(today).days();

		HttpResponse<String> quote = story.broker.post("/api/quotes", story.policy(today, "HIRED_AUTO"));

		assertThat(ok(quote)).isEqualTo(Story.JSON.readTree("""
				{
				  "startDate": "%1$s", "endDate": "%2$s", "termDays": %3$d,
				  "limitAmount": "1000000.00",
				  "basePriceFormula": "$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00",
				  "coverages": [
				    { "code": "GENERAL_LIABILITY", "name": "General liability", "annualPrice": "7300.00", "charge": "7300.00", "formula": "$7,300.00 x %3$d / %3$d days = $7,300.00" },
				    { "code": "HIRED_AUTO", "name": "Hired and non-owned auto", "annualPrice": "1825.00", "charge": "1825.00", "formula": "$1,825.00 x %3$d / %3$d days = $1,825.00" }
				  ],
				  "total": "9125.00"
				}
				""".formatted(today, end, days)));
	}

	@Test
	void aNewPolicyWaitsForItsSignatureAndChargesNothing() {
		Story story = new Story(port).issued("LIQUOR_LIABILITY", "HIRED_AUTO");

		JsonNode page = story.page();

		assertThat(page.propertyNames()).containsExactly("id", "number", "version", "status", "customer",
				"startDate", "endDate", "termDays", "limitAmount", "basePriceFormula", "pricedWith", "annualTotal", "coverages",
				"account", "openLines", "documents", "payments", "refunds", "cancellation", "corrections");
		assertThat(page.get("number").stringValue()).matches("GL-1\\d{5}");
		assertThat(page.get("status").stringValue()).isEqualTo("AWAITING_SIGNATURE");
		assertThat(page.get("annualTotal").stringValue()).isEqualTo("10325.00");
		assertThat(page.get("customer").toString()).isEqualTo("{\"id\":" + story.customerId
				+ ",\"businessName\":\"Maple Street Diner\",\"contactEmail\":\"" + story.email + "\"}");
		assertThat(page.get("coverages")).extracting(coverage -> coverage.get("code").stringValue())
			.containsExactly("GENERAL_LIABILITY", "LIQUOR_LIABILITY", "HIRED_AUTO");
		assertThat(page.get("coverages")).allSatisfy(coverage -> {
			assertThat(coverage.get("status").stringValue()).isEqualTo("AWAITING_SIGNATURE");
			assertThat(coverage.get("effectiveDate").stringValue()).isEqualTo(today.toString());
		});
		assertThat(page.get("account").toString())
			.isEqualTo("{\"amountDue\":\"0.00\",\"credit\":\"0.00\",\"inProgress\":\"0.00\",\"tooSmallToPay\":false}");
		assertThat(page.get("openLines")).isEmpty();
		assertThat(page.get("payments")).isEmpty();
		assertThat(page.get("documents")).singleElement()
			.satisfies(document -> assertThat(document.toString()).isEqualTo("{\"id\":" + story.documentId
					+ ",\"type\":\"POLICY\",\"title\":\"General liability policy "
					+ page.get("number").stringValue()
					+ "\",\"signature\":{\"status\":\"PENDING\",\"method\":\"DOCUSIGN\",\"signedAt\":null},\"coverageName\":null}"));
		assertThat(jdbc.sql("""
				select e.type || ' ' || u.email from policy_events e join users u on u.id = e.actor_id
				where e.policy_id = ?
				""").param(story.policyId).query(String.class).list())
			.containsExactly("ISSUED " + IntegrationTest.BROKER_EMAIL);
	}

	/** Later changes to the customer or to our rates must not change an existing policy. */
	@Test
	void thePriceInputsAreCopiedToThePolicy() {
		Story story = new Story(port).issued();

		jdbc.sql("update customers set annual_sales = 1.00, business_type = 'SHOP' where id = ?")
			.param(story.customerId)
			.update();

		assertThat(story.page().get("basePriceFormula").stringValue())
			.isEqualTo("$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00");
		assertThat(story.page().get("pricedWith").toString())
			.isEqualTo("{\"annualSales\":\"500000.00\",\"businessType\":\"RESTAURANT\",\"limit\":\"ONE_MILLION\"}");
		story.signed(docusign);
		assertThat(story.page().get("account").get("amountDue").stringValue()).isEqualTo("7300.00");
	}

	@Test
	void anActivePolicyExpiresOnItsEndDateWithoutAnyoneSavingIt() {
		Story story = new Story(port).issued(today.minusYears(1).plusDays(1)).signed(docusign).paid(stripe);
		assertThat(story.status()).isEqualTo("ACTIVE");

		// Moves the policy one day back, as if it were tomorrow.
		jdbc.sql("update policies set start_date = start_date - 1, end_date = :today where id = :id")
			.param("today", Term.oneYearFrom(today.minusYears(1)).end())
			.param("id", story.policyId)
			.update();

		assertThat(jdbc.sql("select status from policies where id = ?")
			.param(story.policyId)
			.query(String.class)
			.single()).isEqualTo("ACTIVE");
		assertThat(ok(story.customer.get("/api/policies")).get(0).get("status").stringValue()).isEqualTo("EXPIRED");
	}

	@Test
	void aNameCanNeverBecomeHtmlInTheDocument() {
		Story story = new Story(port, "<script>alert('x')</script> & \"Söhne\"").issued();

		JsonNode document = ok(story.customer.get("/api/policies/" + story.policyId + "/documents")).get(0);

		String html = document.get("content").stringValue();
		assertThat(html).doesNotContain("<script")
			.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;Söhne&quot;");
		assertThat(document.propertyNames()).containsExactly("id", "type", "title", "signature", "coverageName", "content");
		assertThat(docusign.envelope(story.envelope()).html()).as("DocuSign gets the same page").isEqualTo(html);
	}

	@Test
	void theDocumentHoldsEverythingTheCustomerAgreesTo() {
		Story story = new Story(port).issued("HIRED_AUTO");

		String html = ok(story.broker.get("/api/policies/" + story.policyId + "/documents")).get(0)
			.get("content")
			.stringValue();

		assertThat(html).contains("<meta charset=\"utf-8\">", "This policy is fictional.", "Maple Street Diner",
				"General liability", "$7,300.00", "Hired and non-owned auto", "$1,825.00", "$1,000,000.00",
				"Total for one year", "$9,125.00", "$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00",
				"margin-top: 50px; color: #ffffff\">/sign-here/<");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '~', value = { "limit | null | Choose a limit.",
			"limit | \"HUGE\" | This value is not valid.",
			"addOns | [\"HIRED_AUTO\",\"HIRED_AUTO\"] | Each add-on can be picked once.",
			"addOns | [null] | Each add-on can be picked once.",
			"startDate | \"2026-02-30\" | This value is not valid.", "startDate | null | Choose a start date.",
			"customerId | 999999 | This customer does not exist.", "customerId | null | Choose a customer." })
	void wrongChoicesAreNamed(String field, String value, String message) {
		Story story = new Story(port);
		ObjectNode request = (ObjectNode) Story.JSON.readTree(story.policy(today));
		request.set(field, Story.JSON.readTree(value));

		for (HttpResponse<String> answer : List.of(story.broker.post("/api/quotes", request.toString()),
				story.broker.post("/api/policies", request.toString(), key()))) {
			JsonNode error = body(answer, 400);
			assertThat(error.get("code").stringValue()).isEqualTo("VALIDATION_FAILED");
			assertThat(error.get("fields").toString()).isEqualTo("{\"" + field + "\":\"" + message + "\"}");
		}
	}

	@Test
	void theStartDateMustBeInTheAllowedRange() {
		Story story = new Story(port);

		error(story.broker.post("/api/quotes", story.policy(today.plusDays(91))), 400, "VALIDATION_FAILED");
		error(story.broker.post("/api/policies", story.policy(today.minusYears(1)), key()), 400, "VALIDATION_FAILED");
		created(story.broker.post("/api/policies", story.policy(today.plusDays(90)), key()));
	}

	/** Can only happen to a customer saved before the rule, because new ones are checked. */
	@Test
	void salesTooLowToPriceAreNamed() {
		Story story = new Story(port);
		jdbc.sql("update customers set annual_sales = 0.01 where id = ?").param(story.customerId).update();

		assertThat(body(story.broker.post("/api/quotes", story.policy(today)), 400).get("fields").toString())
			.isEqualTo("{\"customerId\":\"These sales are too low to price.\"}");
	}

}
