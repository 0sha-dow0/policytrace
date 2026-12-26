package com.policytrace.web;

import static com.policytrace.Story.change;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;

/** Repeating a request, through the API. Issuing is the best example, because a repeat would make a second policy. */
@IntegrationTest
class IdempotencyKeysTest {

	@LocalServerPort
	int port;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	FakeDocusign docusign;

	final LocalDate today = new BusinessClock().today();

	Story story;

	@BeforeEach
	void aCustomerWithoutPolicies() {
		story = new Story(port);
	}

	@Test
	void theSameKeyGivesTheFirstAnswerEvenAfterThePolicyMovedOn() {
		String[] key = key();
		HttpResponse<String> first = issue(key);
		story.policyId = created(first).get("id").longValue();
		story.documentId = created(first).get("documents").get(0).get("id").longValue();
		story.signed(docusign);

		HttpResponse<String> second = issue(key);

		assertThat(second.statusCode()).isEqualTo(201);
		assertThat(second.body()).as("letter for letter").isEqualTo(first.body());
		assertThat(policies()).isEqualTo(1);
	}

	@Test
	void theSameKeyAtTheSameMomentMakesOnePolicy() {
		String[] key = key();
		TestBrowser secondTab = new TestBrowser(story.broker);

		// Issuing has to wait for the customer's row. By then the first request holds the key.
		List<CompletableFuture<HttpResponse<String>>> both = transaction.execute(status -> {
			jdbc.sql("select id from customers where id = ? for update").param(story.customerId).query(Long.class).single();
			List<CompletableFuture<HttpResponse<String>>> started = List.of(
					CompletableFuture.supplyAsync(() -> issue(key)),
					CompletableFuture.supplyAsync(() -> secondTab.post("/api/policies", story.policy(today), key)));
			waitUntilBlocked(2);
			return started;
		});

		assertThat(created(both.get(0).join())).isEqualTo(created(both.get(1).join()));
		assertThat(policies()).isEqualTo(1);
	}

	@Test
	void anotherKeyIsAnotherPolicy() {
		created(issue(key()));
		created(issue(key()));

		assertThat(policies()).isEqualTo(2);
	}

	@Test
	void afterAnErrorTheKeyCanBeUsedAgain() {
		String[] key = key();
		error(story.broker.post("/api/policies", story.policy(today.plusDays(91)), key), 400, "VALIDATION_FAILED");

		created(issue(key));

		assertThat(policies()).isEqualTo(1);
	}

	@Test
	void theSameKeyForAnotherActionIsRefused() {
		String[] key = key();
		JsonNode page = created(issue(key));

		assertThat(error(story.broker.post("/api/policies/" + page.get("id") + "/withdraw", change(0), key), 409,
				"IDEMPOTENCY_KEY_REUSED"))
			.isEqualTo("This request key was already used for another action.");
		assertThat(ok(story.broker.get("/api/policies/" + page.get("id"))).get("status").stringValue())
			.isEqualTo("AWAITING_SIGNATURE");
	}

	/** Two people can never get each other's answers, whatever key they send. */
	@Test
	void anotherPersonsKeyMeansNothing() {
		Story other = new Story(port).issued().signed(docusign);
		story.issued().signed(docusign);
		String[] key = key();
		JsonNode theirs = created(other.customer.post("/api/policies/" + other.policyId + "/payments", null, key));

		JsonNode mine = created(story.customer.post("/api/policies/" + story.policyId + "/payments", null, key));

		assertThat(mine.get("id")).isNotEqualTo(theirs.get("id"));
	}

	@Test
	void aMissingOrHugeKeyIsRefused() {
		String path = "/api/policies";
		assertThat(error(story.broker.post(path, story.policy(today)), 400, "IDEMPOTENCY_KEY_MISSING"))
			.isEqualTo("This action needs an Idempotency-Key header.");
		error(story.broker.post(path, story.policy(today), "Idempotency-Key", " "), 400, "IDEMPOTENCY_KEY_MISSING");
		error(story.broker.post(path, story.policy(today), "Idempotency-Key", "x".repeat(101)), 400, "BAD_REQUEST");

		assertThat(policies()).isZero();
	}

	private HttpResponse<String> issue(String[] key) {
		return story.broker.post("/api/policies", story.policy(today), key);
	}

	private long policies() {
		return ok(story.customer.get("/api/policies")).size();
	}

	private void waitUntilBlocked(int expected) {
		Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
		int blocked;
		do {
			assertThat(Instant.now()).as("%d requests should be waiting for a lock", expected).isBefore(deadline);
			blocked = jdbc.sql("select count(distinct pid) from pg_locks where not granted")
				.query(Integer.class)
				.single();
		}
		while (blocked < expected);
	}

}
