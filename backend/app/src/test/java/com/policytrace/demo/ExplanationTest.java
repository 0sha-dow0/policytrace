package com.policytrace.demo;

import static com.policytrace.ChangeStory.text;
import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.Story;
import com.policytrace.TestBrowser;

/** What someone reads when they click an amount. The demo data has every kind of entry. */
@DemoTest
class ExplanationTest {

	@LocalServerPort
	int port;

	@Autowired
	DemoData data;

	@Autowired
	JdbcClient jdbc;

	TestBrowser broker;

	@BeforeEach
	void freshDemoData() throws Exception {
		broker = new TestBrowser(port);
		ok(broker.login(BROKER_EMAIL, BROKER_PASSWORD));
		// The first start may still be loading.
		while (ok(broker.get("/api/policies")).isEmpty()) {
			Thread.sleep(100);
		}
		data.reset();
	}

	@Test
	void aFinishedCorrectionIsExactlyAsInTheContract() {
		List<JsonNode> entries = entries(policy("Juniper Cafe"));
		JsonNode charge = entries.get(1);
		JsonNode reversal = entries.get(2);
		JsonNode rebill = entries.get(3);
		JsonNode payment = rebill.get("settledBy");

		assertThat(rebill).isEqualTo(Story.JSON.readTree("""
				{ "id": %s, "type": "REBILL", "title": "Corrected charge: Liquor liability", "amount": "680.55",
				  "words": "You pay for 207 days of Liquor liability, from Sep 30, 2026 to Apr 25, 2027.",
				  "formula": "$1,200.00 x 207 / 365 days = $680.55", "unrounded": "680.5479452055", "priceFormula": null,
				  "changes": [ { "label": "Liquor liability starts", "before": "Oct 7, 2026", "after": "Sep 30, 2026" } ],
				  "effectiveDate": "2026-09-30", "recordedOn": "2026-10-27", "recordedAt": %s, "who": "Broker",
				  "why": "The cafe started serving wine a week earlier.", "reverses": null, "reversedBy": null,
				  "settledBy": { "kind": "PAYMENT", "id": %s, "label": "Visa ending in 4242", "date": "2026-10-28",
				    "amount": "23.02", "stripeId": %s, "demo": true } }
				""".formatted(rebill.get("id"), rebill.get("recordedAt"), payment.get("id"), payment.get("stripeId"))));
		assertThat(text(rebill, "recordedAt")).as("the real time, not the day of the story").startsWith("2026-12-26T");

		assertThat(text(reversal, "title")).isEqualTo("Reversal of the charge: Liquor liability");
		assertThat(text(reversal, "words")).isEqualTo("This takes back the charge of $657.53 for 200 days of Liquor "
				+ "liability, from Oct 7, 2026 to Apr 25, 2027.");
		assertThat(reversal.get("reverses")).isEqualTo(Story.JSON.readTree("""
				{ "id": %s, "title": "Charge: Liquor liability", "amount": "657.53", "recordedOn": "2026-10-07" }
				""".formatted(charge.get("id"))));
		assertThat(reversal.get("settledBy")).as("the same payment").isEqualTo(payment);

		assertThat(reversal.get("changes")).isEqualTo(rebill.get("changes"));

		assertThat(text(charge, "words")).isEqualTo("This was the charge for 200 days of Liquor liability, from Oct 7, "
				+ "2026. It was taken back on Oct 27, 2026.");
		assertThat(text(charge, "why")).isEqualTo("Charged when the added coverage was signed.");
		assertThat(charge.get("changes")).isEmpty();
		assertThat(charge.get("reversedBy").get("id")).isEqualTo(reversal.get("id"));
		assertThat(text(charge.get("reversedBy"), "amount")).isEqualTo("-657.53");
		assertThat(text(charge.get("settledBy"), "amount")).isEqualTo("657.53");
	}

	@Test
	void aFirstChargeWasStartedByTheCustomer() {
		JsonNode premium = entries(policy("Rosewood Bakery")).getFirst();

		assertThat(text(premium, "title")).isEqualTo("Charge: General liability");
		assertThat(text(premium, "words"))
			.isEqualTo("You pay for 365 days of General liability, from Jun 23, 2026 to Jun 23, 2027.");
		assertThat(text(premium, "who")).isEqualTo("Rosewood Bakery");
		assertThat(text(premium, "why")).isEqualTo("Charged when the policy was signed.");
		assertThat(text(premium, "priceFormula")).isEqualTo("$500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00");
	}

	/** Each entry keeps the calculation of its time. A reversal shows the one it takes back. */
	@Test
	void everyPriceIsExplainedWithTheValuesOfItsTime() {
		JsonNode policy = policy("Rosewood Bakery");
		correctPrice(policy, "\"annualSales\":\"600000.00\"");
		correctPrice(policy, "\"annualSales\":\"400000.00\"");
		correctPrice(policy, "\"businessType\":\"RESTAURANT\",\"limit\":\"TWO_MILLION\"");

		String first = "$500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00";
		String second = "$600,000.00 / 1,000 x $7.30 x 1.0 = $4,380.00";
		String third = "$400,000.00 / 1,000 x $7.30 x 1.0 = $2,920.00";
		String fourth = "$400,000.00 / 1,000 x $14.60 x 1.2 = $7,008.00";
		List<JsonNode> entries = entries(policy);
		assertThat(entries).extracting(entry -> text(entry, "type") + " " + text(entry, "priceFormula"))
			.containsExactly("PREMIUM " + first, "ENDORSEMENT null", "REVERSAL " + first, "REBILL " + second,
					"REVERSAL " + second, "REBILL " + third, "REVERSAL " + third, "REBILL " + fourth);
		assertThat(entries.get(3).get("changes")).isEqualTo(Story.JSON.readTree("""
				[ { "label": "Yearly sales", "before": "$500,000.00", "after": "$600,000.00" },
				  { "label": "Yearly price", "before": "$3,650.00", "after": "$4,380.00" } ]
				"""));
		assertThat(entries.get(7).get("changes")).isEqualTo(Story.JSON.readTree("""
				[ { "label": "Business type", "before": "Bakery", "after": "Restaurant" },
				  { "label": "Coverage limit", "before": "$1,000,000.00", "after": "$2,000,000.00" },
				  { "label": "Yearly price", "before": "$2,920.00", "after": "$7,008.00" } ]
				"""));
		assertThat(text(entries.get(3), "words")).isEqualTo("This was the charge for 365 days of General liability, from "
				+ "Jun 23, 2026. It was taken back on Dec 26, 2026.");
	}

	/** One cent more of sales makes no new charge. Only what comes afterwards is explained with it. */
	@Test
	void aCorrectionThatDoesNotChangeThePriceIsStillInTheNextFormula() {
		JsonNode policy = policy("Harbor Books");
		correctPrice(policy, "\"annualSales\":\"500000.01\"");
		ok(broker.post("/api/policies/" + policy.get("id") + "/cancellation",
				"{\"cancelledOn\":\"2026-12-26\",\"cancelledBy\":\"INSURER\",\"version\":" + version(policy)
						+ ",\"reason\":\"Test\"}",
				key()));

		assertThat(entries(policy)).extracting(entry -> text(entry, "type") + " " + text(entry, "priceFormula"))
			.containsExactly("PREMIUM $500,000.00 / 1,000 x $3.65 x 1.0 = $1,825.00",
					"CANCELLATION_CREDIT $500,000.01 / 1,000 x $3.65 x 1.0 = $1,825.00");
	}

	@Test
	void aFormulaThatDoesNotLeadToTheChargedPriceIsNotShown() {
		JsonNode policy = policy("Rosewood Bakery");
		correctPrice(policy, "\"annualSales\":\"600000.00\"");
		jdbc.sql("update policy_events set details = jsonb_set(details, '{annualSales,old}', '\"123456.00\"') "
				+ "where type = 'PRICE_CORRECTED' and policy_id = ?").param(policy.get("id").longValue()).update();

		List<JsonNode> entries = entries(policy);

		assertThat(entries.getFirst().get("priceFormula").isNull()).isTrue();
		assertThat(text(entries.getLast(), "priceFormula")).isEqualTo("$600,000.00 / 1,000 x $7.30 x 1.0 = $4,380.00");
	}

	@Test
	void aCancellationAndItsCorrection() {
		JsonNode policy = policy("Sunny Side Bakery");
		List<JsonNode> before = entries(policy);

		assertThat(before).extracting(entry -> text(entry, "title"))
			.containsExactly("Charge: General liability", "Charge: Hired and non-owned auto",
					"Credit for unused days: General liability", "Credit for unused days: Hired and non-owned auto",
					"Early cancellation fee");
		assertThat(text(before.get(2), "words")).isEqualTo("You get money back for 92 days of General liability that you "
				+ "no longer use, from Dec 12, 2026 to Mar 14, 2027.");
		assertThat(text(before.get(4), "words")).isEqualTo("You pay a fee because you cancelled early. It is 10% of the "
				+ "$1,380.00 credit for unused days.");
		assertThat(text(before.get(4), "formula")).isEqualTo("10% x $1,380.00 = $138.00");
		assertThat(before.get(4).get("effectiveDate").isNull()).isTrue();
		assertThat(text(before.get(4), "why")).isEqualTo("The owner retired and closed the bakery.");
		JsonNode refund = before.get(4).get("settledBy");
		assertThat(text(refund, "kind") + " " + text(refund, "label") + " " + text(refund, "date") + " "
				+ text(refund, "amount")).isEqualTo("REFUND Visa ending in 4242 2026-12-13 1242.00");
		assertThat(text(refund, "stripeId")).startsWith("re_fake_");

		assertThat(before).extracting(entry -> text(entry, "priceFormula"))
			.containsExactly("$500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00", null,
					"$500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00", null, null);
		assertThat(before).allSatisfy(entry -> assertThat(entry.get("changes")).isEmpty());

		correctPrice(policy, "\"annualSales\":\"600000.00\"");
		List<JsonNode> after = entries(policy);

		assertThat(after.subList(5, after.size())).extracting(entry -> text(entry, "title"))
			.containsExactly("Reversal of the charge: General liability", "Corrected charge: General liability",
					"Reversal of the credit: General liability", "Credit for unused days: General liability",
					"Reversal of the early cancellation fee", "Early cancellation fee");
		assertThat(text(after.get(7), "words")).isEqualTo("This takes back the credit of $920.00 for 92 days of General "
				+ "liability, from Dec 12, 2026 to Mar 14, 2027.");
		assertThat(text(after.get(9), "words")).isEqualTo("This takes back the early cancellation fee of $138.00.");
		assertThat(after).allSatisfy(entry -> {
			if (!entry.get("reverses").isNull()) {
				assertThat(entry.get("reverses").get("id")).isIn(before.stream().map(each -> each.get("id")).toList());
			}
		});
		assertThat(after.get(10).get("settledBy").isNull()).as("still open").isTrue();

		assertThat(text(after.get(2), "words")).isEqualTo("This was the credit for 92 unused days of General liability, "
				+ "from Dec 12, 2026. It was taken back on Dec 26, 2026.");
		assertThat(text(after.get(4), "words")).isEqualTo("This was the early cancellation fee, 10% of the $1,380.00 "
				+ "credit for unused days. It was taken back on Dec 26, 2026.");
		assertThat(text(after.get(3), "words")).as("the credit of the added coverage still stands")
			.startsWith("You get money back for 92 days");
		assertThat(List.of(after.get(2), after.get(7), after.get(8))).as("the old credit, its reversal, the new one")
			.extracting(entry -> text(entry, "priceFormula"))
			.containsExactly("$500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00",
					"$500,000.00 / 1,000 x $7.30 x 1.0 = $3,650.00", "$600,000.00 / 1,000 x $7.30 x 1.0 = $4,380.00");
		assertThat(after.get(8).get("changes")).hasSize(2);
	}

	@Test
	void anotherCustomerCannotReadIt() {
		JsonNode entry = entries(policy("Rosewood Bakery")).getFirst();
		TestBrowser harbor = new TestBrowser(port);
		ok(harbor.login("owner@harborbooks.example", POLICYHOLDER_PASSWORD));

		error(harbor.get("/api/ledger-entries/" + entry.get("id") + "/explanation"), 404, "NOT_FOUND");
		TestBrowser rosewood = new TestBrowser(port);
		ok(rosewood.login("owner@rosewoodbakery.example", POLICYHOLDER_PASSWORD));
		assertThat(ok(rosewood.get("/api/ledger-entries/" + entry.get("id") + "/explanation"))).isEqualTo(entry);
	}

	/** @param values what was wrong, as JSON */
	private void correctPrice(JsonNode policy, String values) {
		ok(broker.post("/api/policies/" + policy.get("id") + "/price-corrections",
				"{\"version\":" + version(policy) + "," + values + ",\"reason\":\"Wrong form\"}", key()));
	}

	private JsonNode version(JsonNode policy) {
		return ok(broker.get("/api/policies/" + policy.get("id"))).get("version");
	}

	/** The explanation of every entry on the statement, oldest first. */
	private List<JsonNode> entries(JsonNode policy) {
		List<JsonNode> entries = new ArrayList<>();
		for (JsonNode line : ok(broker.get("/api/policies/" + policy.get("id") + "/statement")).get("lines")) {
			if (text(line, "kind").equals("ENTRY")) {
				JsonNode entry = ok(broker.get("/api/ledger-entries/" + line.get("id") + "/explanation"));
				assertThat(text(entry, "amount")).isEqualTo(text(line, "amount"));
				entries.add(entry);
			}
		}
		return entries;
	}

	private JsonNode policy(String customer) {
		for (JsonNode row : ok(broker.get("/api/policies"))) {
			if (text(row, "customerName").equals(customer)) {
				return ok(broker.get("/api/policies/" + row.get("id")));
			}
		}
		throw new AssertionError("No policy of " + customer);
	}

}
