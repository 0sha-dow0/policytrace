package com.policytrace;

import java.net.http.HttpResponse;
import java.time.LocalDate;

import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** A policy for Jan 1, 2026 to Jan 1, 2027, like the examples in the README, and what a broker can change on it. */
public class ChangeStory extends Story {

	public static final String AUTO = "HIRED_AUTO";

	public static final String LIQUOR = "LIQUOR_LIABILITY";

	private final FakeDocusign docusign;

	private final FakeStripe stripe;

	public ChangeStory(int port, FakeDocusign docusign, FakeStripe stripe) {
		this(port, docusign, stripe, "500000.00");
	}

	public ChangeStory(int port, FakeDocusign docusign, FakeStripe stripe, String annualSales) {
		super(port, "Maple Street Diner", annualSales);
		this.docusign = docusign;
		this.stripe = stripe;
	}

	public ChangeStory issued2026(String... addOns) {
		issued(LocalDate.of(2026, 1, 1), addOns);
		return this;
	}

	/** Signed, and everything so far is paid. */
	public ChangeStory active(String... addOns) {
		issued2026(addOns).signed(docusign).paid(stripe);
		return this;
	}

	/** Adds a coverage, and the customer signs it. */
	public ChangeStory added(String code, String date) {
		created(add(version(), code, date));
		documentId = coverage(code).get("documentId").longValue();
		signed(docusign);
		return this;
	}

	public ChangeStory allPaid() {
		paid(stripe);
		return this;
	}

	public HttpResponse<String> add(long version, String code, String date) {
		return broker.post("/api/policies/" + policyId + "/coverages",
				"{\"version\":" + version + ",\"code\":\"" + code + "\",\"effectiveDate\":\"" + date + "\"}", key());
	}

	public HttpResponse<String> previewAdd(String code, String date) {
		return broker.post("/api/policies/" + policyId + "/coverages/preview",
				"{\"code\":\"" + code + "\",\"effectiveDate\":\"" + date + "\"}");
	}

	public HttpResponse<String> withdrawCoverage(String code, long version) {
		return broker.post("/api/coverages/" + id(code) + "/withdraw", change(version), key());
	}

	public HttpResponse<String> correctDate(String code, long version, String date) {
		return broker.post(datePath(code), dateBody(version, date), key());
	}

	public HttpResponse<String> previewDate(String code, String date) {
		return broker.post(datePath(code) + "/preview", "{\"effectiveDate\":\"" + date + "\"}");
	}

	public String datePath(String code) {
		return "/api/coverages/" + id(code) + "/corrections";
	}

	public static String dateBody(long version, String date) {
		return "{\"version\":" + version + ",\"effectiveDate\":\"" + date + "\",\"reason\":\"Wrong date entered\"}";
	}

	/** @param values names and values, one after the other */
	public HttpResponse<String> correctPrice(long version, String... values) {
		return broker.post("/api/policies/" + policyId + "/price-corrections",
				body(values).put("version", version).put("reason", "Wrong application form").toString(), key());
	}

	public HttpResponse<String> previewPrice(String... values) {
		return broker.post("/api/policies/" + policyId + "/price-corrections/preview", body(values).toString());
	}

	public HttpResponse<String> correctCustomer(String name, String contactEmail) {
		return broker.post("/api/customers/" + customerId + "/corrections",
				body("businessName", name, "contactEmail", contactEmail, "reason", "Typing mistake").toString(), key());
	}

	/** The newest one with this code. */
	public JsonNode coverage(String code) {
		JsonNode found = null;
		for (JsonNode coverage : page().get("coverages")) {
			found = coverage.get("code").stringValue().equals(code) ? coverage : found;
		}
		return found;
	}

	public long id(String code) {
		return coverage(code).get("id").longValue();
	}

	/** For example: due 35.00, credit 0.00, in progress 0.00 */
	public String account() {
		return account(page());
	}

	public static String account(JsonNode page) {
		JsonNode account = page.get("account");
		return "due " + text(account, "amountDue") + ", credit " + text(account, "credit") + ", in progress "
				+ text(account, "inProgress");
	}

	public JsonNode statement() {
		return ok(broker.get("/api/policies/" + policyId + "/statement"));
	}

	public static String text(JsonNode node, String field) {
		return node.get(field).stringValue(null);
	}

	private static ObjectNode body(String... values) {
		ObjectNode body = JSON.createObjectNode();
		for (int i = 0; i < values.length; i += 2) {
			body.put(values[i], values[i + 1]);
		}
		return body;
	}

}
