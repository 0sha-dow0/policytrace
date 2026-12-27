package com.policytrace.customer;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static com.policytrace.IntegrationTest.POLICYHOLDER_EMAIL;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static com.policytrace.Story.body;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

import org.springframework.boot.test.web.server.LocalServerPort;

import com.policytrace.BusinessClock;
import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.TestBrowser;

@IntegrationTest
class CustomerApiTest {

	@LocalServerPort
	int port;

	TestBrowser broker;

	String email = "owner-" + UUID.randomUUID() + "@maplestreet.example";

	@BeforeEach
	void brokerLogsIn() {
		broker = new TestBrowser(port);
		ok(broker.login(BROKER_EMAIL, BROKER_PASSWORD));
	}

	@Test
	void aNewCustomerIsListedFirstAndCanLogIn() {
		JsonNode customer = created(create("Maple Street Diner", "RESTAURANT", "500000.00", email));

		assertThat(customer.toString()).isEqualTo("{\"id\":" + customer.get("id")
				+ ",\"businessName\":\"Maple Street Diner\",\"businessType\":\"RESTAURANT\","
				+ "\"annualSales\":\"500000.00\",\"contactEmail\":\"" + email + "\"}");
		assertThat(ok(broker.get("/api/customers")).get(0)).isEqualTo(customer);

		JsonNode login = ok(new TestBrowser(port).login(email, POLICYHOLDER_PASSWORD));
		assertThat(login.get("role").stringValue()).isEqualTo("POLICYHOLDER");
		assertThat(login.get("customerId")).isEqualTo(customer.get("id"));
		assertThat(login.get("customerName").stringValue()).isEqualTo("Maple Street Diner");
	}

	@Test
	void spacesAndCapitalsInTheEmailDoNotMatter() {
		JsonNode customer = created(create("  Maple  ", "SHOP", "1000", "  " + email.toUpperCase() + " "));

		assertThat(customer.get("businessName").stringValue()).isEqualTo("Maple");
		assertThat(customer.get("annualSales").stringValue()).isEqualTo("1000.00");
		assertThat(customer.get("contactEmail").stringValue()).isEqualTo(email);
	}

	@Test
	void anEmailWithALoginIsRefused() {
		for (String taken : List.of(BROKER_EMAIL, POLICYHOLDER_EMAIL.toUpperCase())) {
			HttpResponse<String> refused = create("Maple", "SHOP", "500000.00", taken);

			assertThat(error(refused, 409, "EMAIL_TAKEN")).isEqualTo("This email already has a login.");
			assertThat(refused.body()).contains("\"fields\":{\"contactEmail\":");
		}
	}

	@Test
	void theSameEmailTwiceAtTheSameMomentMakesOneCustomer() {
		int before = ok(broker.get("/api/customers")).size();
		List<TestBrowser> tabs = List.of(new TestBrowser(broker), new TestBrowser(broker));

		List<Integer> answers = tabs.stream()
			.map(tab -> CompletableFuture.supplyAsync(() -> create(tab, "Maple", "SHOP", "500000.00", email)))
			.toList()
			.stream()
			.map(answer -> answer.join().statusCode())
			.toList();

		assertThat(answers).containsExactlyInAnyOrder(201, 409);
		assertThat(ok(broker.get("/api/customers"))).hasSize(before + 1);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "'' | SHOP | 1000.00 | a@b.example | businessName | Enter the business name.",
			"'a\u0000b' | SHOP | 1000.00 | a@b.example | businessName | This contains a character we cannot save.",
			"Maple | FARM | 1000.00 | a@b.example | businessType | This value is not valid.",
			"Maple | SHOP | lots | a@b.example | annualSales | Enter an amount such as 500000.00.",
			"Maple | SHOP | 1.234 | a@b.example | annualSales | Enter an amount such as 500000.00.",
			"Maple | SHOP | -5.00 | a@b.example | annualSales | Enter an amount such as 500000.00.",
			"Maple | SHOP | 10000000000.00 | a@b.example | annualSales | Enter an amount such as 500000.00.",
			"Maple | SHOP | 0.00 | a@b.example | annualSales | The sales amount must be above zero.",
			"Maple | SHOP | 113.00 | a@b.example | annualSales | These sales are too low to price.",
			"Maple | SHOP | 1000.00 | '' | contactEmail | Enter the contact email.",
			"Maple | SHOP | 1000.00 | nobody | contactEmail | Enter a valid email.",
			// Stripe refuses it, so this customer could never pay.
			"Maple | SHOP | 1000.00 | owner@maple | contactEmail | Enter a valid email.",
			"Maple | SHOP | 1000.00 | owner@maple. | contactEmail | Enter a valid email." })
	void wrongValuesAreNamed(String name, String type, String sales, String contactEmail, String field,
			String message) {
		JsonNode error = body(create(name, type, sales, contactEmail), 400);

		assertThat(error.get("code").stringValue()).isEqualTo("VALIDATION_FAILED");
		assertThat(error.get("fields").toString()).isEqualTo("{\"" + field + "\":\"" + message + "\"}");
	}

	/** DocuSign takes no more than 100 characters for a signer's name and email. */
	@Test
	void namesAndEmailsCanBeAsLongAsDocusignTakes() {
		String longest = UUID.randomUUID() + "@" + "m".repeat(55) + ".example";
		assertThat(longest).hasSize(100);
		String name = "N".repeat(100);
		created(create(name, "SHOP", "500000.00", longest));

		assertThat(body(create(name + "N", "SHOP", "500000.00", "b" + longest), 400).get("fields"))
			.isEqualTo(Story.JSON.readTree("""
					{ "businessName": "Use at most 100 characters.", "contactEmail": "Use at most 100 characters." }
					"""));
	}

	/** $0.4745 a year with the $1M limit, but $0.5694 with the $2M limit. That one can be paid. */
	@Test
	void lowSalesAreFineAsLongAsOneLimitCanBePriced() {
		JsonNode customer = created(create("Maple", "SHOP", "130.00", email));
		String request = "{\"customerId\":" + customer.get("id") + ",\"limit\":\"ONE_MILLION\",\"startDate\":\""
				+ new BusinessClock().today() + "\"}";

		assertThat(body(broker.post("/api/quotes", request), 400).get("fields").toString())
			.isEqualTo("{\"customerId\":\"These sales are too low to price.\"}");
		assertThat(ok(broker.post("/api/quotes", request.replace("ONE", "TWO"))).get("total").stringValue())
			.isEqualTo("0.57");
	}

	@Test
	void missingValuesAreNamed() {
		JsonNode error = body(broker.post("/api/customers", "{}"), 400);

		assertThat(error.get("fields").propertyNames()).containsExactlyInAnyOrder("businessName", "businessType",
				"annualSales", "contactEmail");
	}

	private HttpResponse<String> create(String name, String type, String sales, String contactEmail) {
		return create(broker, name, type, sales, contactEmail);
	}

	private static HttpResponse<String> create(TestBrowser browser, String name, String type, String sales,
			String contactEmail) {
		return browser.post("/api/customers", Story.JSON.writeValueAsString(Story.JSON.createObjectNode()
			.put("businessName", name)
			.put("businessType", type)
			.put("annualSales", sales)
			.put("contactEmail", contactEmail)));
	}

}
