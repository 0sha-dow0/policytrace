package com.policytrace.policy;

import static com.policytrace.Story.change;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.stream.Stream;

import tools.jackson.databind.JsonNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;

/** Who may call what. Every path of the milestone is in the two lists, so a new one is easy to add. */
@IntegrationTest
@TestInstance(Lifecycle.PER_CLASS)
class AccessTest {

	static final String BODY = change(0);

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	/** Someone else's signed policy with an open payment. */
	Story theirs;

	long payment;

	JsonNode entry;

	Story mine;

	@BeforeEach
	void twoCustomers() {
		if (theirs == null) {
			theirs = new Story(port).issued().signed(docusign);
			entry = theirs.page().get("openLines").get(0).get("id");
			payment = theirs.pressPay();
			mine = new Story(port).issued();
		}
	}

	static Stream<String> forEveryone() {
		return Stream.of("GET /api/policies/{policy}", "GET /api/policies/{policy}/documents",
				"GET /api/policies/{policy}/statement", "GET /api/policies/{policy}/history",
				"GET /api/ledger-entries/{entry}/explanation",
				"POST /api/documents/{document}/refresh-signature", "GET /api/payments/{payment}");
	}

	static Stream<String> policyholderOnly() {
		return Stream.of("POST /api/documents/{document}/sign", "POST /api/policies/{policy}/payments");
	}

	static Stream<String> brokerOnly() {
		return Stream.of("GET /api/customers", "POST /api/customers", "POST /api/quotes", "POST /api/policies",
				"POST /api/policies/{policy}/withdraw", "POST /api/documents/{document}/paper-signature",
				"POST /api/policies/{policy}/coverages", "POST /api/policies/{policy}/coverages/preview",
				"POST /api/coverages/{coverage}/withdraw", "POST /api/coverages/{coverage}/corrections",
				"POST /api/coverages/{coverage}/corrections/preview", "POST /api/policies/{policy}/price-corrections",
				"POST /api/policies/{policy}/price-corrections/preview", "POST /api/customers/{customer}/corrections",
				"GET /api/integration-events", "GET /api/reconciliation", "POST /api/reconciliation/check",
				"POST /api/demo/reset");
	}

	static Stream<String> forPolicyholders() {
		return Stream.concat(forEveryone(), policyholderOnly());
	}

	static Stream<String> all() {
		return Stream.of(forEveryone(), policyholderOnly(), brokerOnly(), Stream.of("GET /api/policies"))
			.flatMap(paths -> paths);
	}

	static Stream<String> changes() {
		return all().filter(path -> path.startsWith("POST"));
	}

	/** The same answer as for a record that does not exist, so nobody learns that it does. */
	@ParameterizedTest
	@MethodSource("forPolicyholders")
	void anotherCustomersRecordIsNotFound(String path) {
		HttpResponse<String> existing = call(mine.customer, theirs(path));
		HttpResponse<String> missing = call(mine.customer, path.replaceAll("\\{.*?}", "999999"));

		error(existing, 404, "NOT_FOUND");
		assertThat(existing.body()).isEqualTo(missing.body());
		assertThat(theirs.version()).isEqualTo(1);
	}

	@ParameterizedTest
	@MethodSource("brokerOnly")
	void aPolicyholderCannotUseTheBrokersPaths(String path) {
		error(call(theirs.customer, theirs(path)), 403, "FORBIDDEN");
	}

	@ParameterizedTest
	@MethodSource("policyholderOnly")
	void theBrokerCannotSignOrPayForACustomer(String path) {
		error(call(theirs.broker, theirs(path)), 403, "FORBIDDEN");
	}

	@ParameterizedTest
	@MethodSource("forEveryone")
	void theBrokerAndTheOwnerSeeTheRecord(String path) {
		ok(call(theirs.broker, theirs(path)));
		ok(call(theirs.customer, theirs(path)));
	}

	@ParameterizedTest
	@MethodSource("all")
	void withoutALoginEverythingIs401(String path) {
		TestBrowser stranger = new TestBrowser(port);
		stranger.get("/api/auth/me");

		error(call(stranger, theirs(path)), 401, "UNAUTHENTICATED");
	}

	@Test
	void aRecordThatDoesNotExistIsNotFoundForTheBrokerToo() {
		for (String path : new String[] { "GET /api/policies/999999", "GET /api/policies/999999/documents",
				"GET /api/payments/999999", "POST /api/policies/999999/withdraw",
				"GET /api/policies/999999/history", "GET /api/ledger-entries/999999/explanation",
				"POST /api/documents/999999/refresh-signature", "POST /api/documents/999999/paper-signature" }) {
			error(call(mine.broker, path), 404, "NOT_FOUND");
		}
	}

	/** Here the values must be right, because they are checked first. */
	@Test
	void aChangeToARecordThatDoesNotExistIsNotFound() {
		String body = """
				{ "version": 1, "reason": "x", "code": "HIRED_AUTO", "effectiveDate": "2026-06-15", "limit": "TWO_MILLION",
				  "businessName": "Maple", "contactEmail": "new@maple.example" }
				""";
		for (String path : new String[] { "/api/policies/999999/coverages", "/api/policies/999999/coverages/preview",
				"/api/coverages/999999/withdraw", "/api/coverages/999999/corrections",
				"/api/coverages/999999/corrections/preview", "/api/policies/999999/price-corrections",
				"/api/policies/999999/price-corrections/preview", "/api/customers/999999/corrections" }) {
			error(mine.broker.post(path, body, key()), 404, "NOT_FOUND");
		}
	}

	/** The website never sends these, but a mistake by the caller is never our error. */
	@Test
	void aNegativeNumberIsNotFoundEither() {
		for (String path : new String[] { "GET /api/policies/-1", "GET /api/policies/-1/documents",
				"POST /api/policies/-1/payments", "GET /api/payments/-1", "POST /api/documents/-1/sign",
				"POST /api/documents/-1/refresh-signature" }) {
			error(call(mine.customer, path), 404, "NOT_FOUND");
		}
		error(call(mine.broker, "POST /api/policies/-1/withdraw"), 404, "NOT_FOUND");
	}

	/** Only the webhook works without a CSRF token. */
	@ParameterizedTest
	@MethodSource("changes")
	void everyChangeNeedsTheCsrfToken(String path) {
		TestBrowser broker = new TestBrowser(port);
		broker.setCookie("PT_SESSION", mine.broker.cookie("PT_SESSION"));

		error(call(broker, theirs(path)), 403, "CSRF_TOKEN_INVALID");
	}

	private String theirs(String path) {
		return path.replace("{policy}", String.valueOf(theirs.policyId))
			.replace("{document}", String.valueOf(theirs.documentId))
			.replace("{payment}", String.valueOf(payment))
			.replace("{entry}", entry.toString())
			.replace("{customer}", String.valueOf(theirs.customerId))
			.replace("{coverage}", theirs.page().get("coverages").get(0).get("id").toString());
	}

	private static HttpResponse<String> call(TestBrowser person, String methodAndPath) {
		String path = methodAndPath.substring(methodAndPath.indexOf(' ') + 1);
		return methodAndPath.startsWith("GET") ? person.get(path) : person.post(path, BODY, key());
	}

}
