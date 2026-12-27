package com.policytrace;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.signing.SigningGateway.State;

/**
 * One customer, their policy, and the two people working with it, over real HTTP. Each test makes its own, so
 * tests do not see each other's policies. The customer is a restaurant with $500,000 of sales, so the main cover
 * costs $7,300.00 a year.
 */
public class Story {

	public static final JsonMapper JSON = JsonMapper.shared();

	public final TestBrowser broker;

	public final TestBrowser customer;

	public final long customerId;

	public final String email;

	public long policyId;

	public long documentId;

	public Story(int port) {
		this(port, "Maple Street Diner");
	}

	public Story(int port, String businessName) {
		this(port, businessName, "500000.00");
	}

	public Story(int port, String businessName, String annualSales) {
		broker = new TestBrowser(port);
		ok(broker.login(IntegrationTest.BROKER_EMAIL, IntegrationTest.BROKER_PASSWORD));
		email = "owner-" + UUID.randomUUID() + "@maplestreet.example";
		String body = JSON.writeValueAsString(JSON.createObjectNode()
			.put("businessName", businessName)
			.put("businessType", "RESTAURANT")
			.put("annualSales", annualSales)
			.put("contactEmail", email));
		customerId = created(broker.post("/api/customers", body)).get("id").longValue();
		customer = new TestBrowser(port);
		ok(customer.login(email, IntegrationTest.POLICYHOLDER_PASSWORD));
	}

	/** Issues a policy that starts today. */
	public Story issued(String... addOns) {
		return issued(new BusinessClock().today(), addOns);
	}

	public Story issued(LocalDate startDate, String... addOns) {
		JsonNode page = created(broker.post("/api/policies", policy(startDate, addOns), key()));
		policyId = page.get("id").longValue();
		documentId = page.get("documents").get(0).get("id").longValue();
		return this;
	}

	/** The body for a quote or a new policy. */
	public String policy(LocalDate startDate, String... addOns) {
		return JSON.writeValueAsString(JSON.createObjectNode()
			.put("customerId", customerId)
			.put("limit", "ONE_MILLION")
			.put("startDate", startDate.toString())
			.set("addOns", JSON.valueToTree(List.of(addOns))));
	}

	/** Signs at DocuSign and comes back. */
	public Story signed(FakeDocusign docusign) {
		docusign.set(envelope(), State.Status.SIGNED);
		ok(refreshSignature(customer));
		return this;
	}

	/** Presses Sign. @return the envelope at DocuSign */
	public String envelope() {
		String url = ok(customer.post("/api/documents/" + documentId + "/sign", null)).get("url").stringValue();
		return url.substring(url.lastIndexOf('/') + 1);
	}

	public HttpResponse<String> refreshSignature(TestBrowser person) {
		return person.post("/api/documents/" + documentId + "/refresh-signature", null);
	}

	public HttpResponse<String> signOnPaper(TestBrowser person, long version) {
		return person.post("/api/documents/" + documentId + "/paper-signature", change(version), key());
	}

	/** Presses Pay. @return our id of the payment */
	public long pressPay() {
		return created(pay(customer)).get("id").longValue();
	}

	public HttpResponse<String> pay(TestBrowser person) {
		return person.post("/api/policies/" + policyId + "/payments", null, key());
	}

	/** Pays with a Visa card and comes back. */
	public Story paid(FakeStripe stripe) {
		long payment = pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		assertThat(payment(payment).get("status").stringValue()).isEqualTo("SUCCEEDED");
		return this;
	}

	public JsonNode payment(long paymentId) {
		return ok(customer.get("/api/payments/" + paymentId));
	}

	public HttpResponse<String> withdraw(long version) {
		return broker.post("/api/policies/" + policyId + "/withdraw", change(version), key());
	}

	public JsonNode page() {
		return ok(broker.get("/api/policies/" + policyId));
	}

	public long version() {
		return page().get("version").longValue();
	}

	public String status() {
		return page().get("status").stringValue();
	}

	public static String change(long version) {
		return "{\"version\":" + version + ",\"reason\":\"Test reason\"}";
	}

	/** The header with a new key, as the browser sends it for a new action. */
	public static String[] key() {
		return new String[] { "Idempotency-Key", UUID.randomUUID().toString() };
	}

	public static JsonNode ok(HttpResponse<String> response) {
		return body(response, 200);
	}

	public static JsonNode created(HttpResponse<String> response) {
		return body(response, 201);
	}

	public static JsonNode body(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return JSON.readTree(response.body());
	}

	/** Checks status and code of an error. @return the message for people */
	public static String error(HttpResponse<String> response, int status, String code) {
		JsonNode body = body(response, status);
		assertThat(body.get("code").stringValue()).isEqualTo(code);
		return body.get("message").stringValue();
	}

}
