package com.policytrace.policy;

import static com.policytrace.ChangeStory.AUTO;
import static com.policytrace.ChangeStory.LIQUOR;
import static com.policytrace.ChangeStory.account;
import static com.policytrace.ChangeStory.text;
import static com.policytrace.Story.body;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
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
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.signing.SigningGateway.State;

import tools.jackson.databind.JsonNode;

@InJuly2026
class AddedCoverageTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@Autowired
	JdbcClient jdbc;

	@AfterEach
	void docusignWorksAgain() {
		docusign.reset();
	}

	@Test
	void anAddedCoverageWaitsForItsSignatureAndChargesNothing() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();

		JsonNode page = created(story.add(2, AUTO, "2026-06-15"));

		assertThat(page).isEqualTo(story.page());
		assertThat(page.get("version").longValue()).isEqualTo(3);
		assertThat(text(page, "status")).isEqualTo("ACTIVE");
		assertThat(account(page)).isEqualTo("due 0.00, credit 0.00, in progress 0.00");
		JsonNode document = page.get("documents").get(0);
		JsonNode coverage = page.get("coverages").get(1);
		assertThat(coverage.toString()).isEqualTo("{\"id\":" + coverage.get("id")
				+ ",\"code\":\"HIRED_AUTO\",\"name\":\"Hired and non-owned auto\",\"annualPrice\":\"1825.00\","
				+ "\"status\":\"AWAITING_SIGNATURE\",\"effectiveDate\":\"2026-06-15\",\"canCorrectDate\":false,"
				+ "\"documentId\":" + document.get("id") + "}");
		assertThat(page.get("coverages").get(0).get("canCorrectDate").booleanValue()).isFalse();
		assertThat(page.get("coverages").get(0).get("documentId").isNull()).isTrue();
		assertThat(text(document, "type")).isEqualTo("ENDORSEMENT");
		assertThat(text(document, "coverageName")).isEqualTo("Hired and non-owned auto");
		assertThat(text(document.get("signature"), "status")).isEqualTo("PENDING");
		assertThat(events(story, "COVERAGE_ADDED")).isEqualTo(1);
		assertThat(text(ok(story.customer.get("/api/policies/" + story.policyId + "/documents")).get(0), "content"))
			.contains("Hired and non-owned auto", "Jun 15, 2026", "$1,825.00 x 200 / 365 days = $1,000.00",
					"/sign-here/");
	}

	@Test
	void signingItConfirmsAndChargesOnlyThisCoverage() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		created(story.add(2, LIQUOR, "2026-06-15"));
		story.added(AUTO, "2026-12-31");

		JsonNode page = story.page();

		assertThat(text(page, "status")).as("the policy stays active, paid or not").isEqualTo("ACTIVE");
		assertThat(page.get("version").longValue()).isEqualTo(5);
		assertThat(text(story.coverage(AUTO), "status")).isEqualTo("CONFIRMED");
		assertThat(story.coverage(AUTO).get("canCorrectDate").booleanValue()).isTrue();
		assertThat(story.coverage(AUTO).get("documentId").isNull()).isTrue();
		assertThat(text(story.coverage(LIQUOR), "status")).isEqualTo("AWAITING_SIGNATURE");
		assertThat(page.get("openLines")).singleElement().satisfies(line -> {
			assertThat(text(line, "type")).isEqualTo("ENDORSEMENT");
			assertThat(text(line, "formula")).isEqualTo("$1,825.00 x 1 / 365 days = $5.00");
		});
	}

	@Test
	void aPaperSignatureHasTheSameEffect() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		story.documentId = created(story.add(2, AUTO, "2026-06-15")).get("documents").get(0).get("id").longValue();

		JsonNode page = ok(story.signOnPaper(story.broker, 3));

		assertThat(page).isEqualTo(story.page());
		assertThat(page.get("version").longValue()).isEqualTo(4);
		assertThat(account(page)).isEqualTo("due 1000.00, credit 0.00, in progress 0.00");
		assertThat(text(page, "status")).isEqualTo("ACTIVE");
		error(story.signOnPaper(story.broker, 4), 409, "NOT_POSSIBLE_NOW");
	}

	@Test
	void theBrokerCanWithdrawItBeforeItIsSignedAndAddItAgain() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		story.documentId = created(story.add(2, AUTO, "2026-06-15")).get("documents").get(0).get("id").longValue();
		String envelope = story.envelope();

		JsonNode page = ok(story.withdrawCoverage(AUTO, 3));

		assertThat(page).isEqualTo(story.page());
		assertThat(page.get("version").longValue()).isEqualTo(4);
		assertThat(text(page, "status")).isEqualTo("ACTIVE");
		assertThat(text(page, "annualTotal")).isEqualTo("7300.00");
		assertThat(text(story.coverage(AUTO), "status")).isEqualTo("WITHDRAWN");
		assertThat(text(page.get("documents").get(0).get("signature"), "status")).isEqualTo("CLOSED");
		assertThat(text(page.get("documents").get(1).get("signature"), "status")).isEqualTo("SIGNED");
		assertThat(docusign.envelope(envelope).state().status()).isEqualTo(State.Status.CANCELLED);
		assertThat(events(story, "COVERAGE_WITHDRAWN")).isEqualTo(1);
		assertThat(error(story.withdrawCoverage(AUTO, 4), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This coverage is already withdrawn.");

		story.added(AUTO, "2026-06-08");
		assertThat(story.account()).isEqualTo("due 1035.00, credit 0.00, in progress 0.00");
		assertThat(error(story.withdrawCoverage(AUTO, story.version()), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This coverage is already signed.");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"LIQUOR_LIABILITY | 2026-06-15 | code | This coverage is already on the policy.",
			"HIRED_AUTO | 2025-12-31 | effectiveDate | Choose a date from Jan 1, 2026 to Dec 31, 2026.",
			"HIRED_AUTO | 2027-01-01 | effectiveDate | Choose a date from Jan 1, 2026 to Dec 31, 2026.",
			"HIRED_AUTO | 2026-06-31 | effectiveDate | This value is not valid.",
			"GENERAL_LIABILITY | 2026-06-15 | code | This value is not valid." })
	void aWrongChoiceIsNamed(String code, String date, String field, String message) {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active(LIQUOR);

		for (HttpResponse<String> answer : List.of(story.previewAdd(code, date), story.add(2, code, date))) {
			assertThat(body(answer, 400).get("fields").toString())
				.isEqualTo("{\"" + field + "\":\"" + message + "\"}");
		}
		assertThat(story.version()).isEqualTo(2);
	}

	@Test
	void onlyAnActivePolicyThatHasNotExpiredCanGetMore() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026(AUTO);
		assertThat(error(story.withdrawCoverage(AUTO, 0), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("The policy itself is not signed yet. Withdraw the whole policy.");
		story.signed(docusign);
		for (HttpResponse<String> answer : List.of(story.previewAdd(LIQUOR, "2026-06-15"),
				story.add(1, LIQUOR, "2026-06-15"))) {
			assertThat(error(answer, 409, "NOT_POSSIBLE_NOW"))
				.isEqualTo("Coverage can only be added to an active policy.");
		}

		story.paid(stripe);
		error(story.add(1, LIQUOR, "2026-06-15"), 409, "POLICY_CHANGED");
		jdbc.sql("update policies set start_date = '2025-07-06', end_date = '2026-07-06' where id = ?")
			.param(story.policyId)
			.update();
		assertThat(story.status()).isEqualTo("EXPIRED");
		error(story.add(2, LIQUOR, "2026-06-15"), 409, "NOT_POSSIBLE_NOW");
	}

	private long events(ChangeStory story, String type) {
		return jdbc.sql("select count(*) from policy_events where policy_id = ? and type = ?")
			.params(story.policyId, type)
			.query(Long.class)
			.single();
	}

}
