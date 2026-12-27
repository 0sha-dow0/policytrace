package com.policytrace.customer;

import static com.policytrace.ChangeStory.AUTO;
import static com.policytrace.ChangeStory.text;
import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static com.policytrace.Story.body;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.ChangeStory;
import com.policytrace.InJuly2026;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.signing.SigningGateway.Signer;
import com.policytrace.signing.SigningGateway.State;

import tools.jackson.databind.JsonNode;

@InJuly2026
class CustomerCorrectionTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@Autowired
	JdbcClient jdbc;

	final String rightEmail = "right-" + UUID.randomUUID() + "@maplestreet.example";

	@AfterEach
	void docusignWorksAgain() {
		docusign.reset();
	}

	@Test
	void theEmailIsAlsoTheLogin() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active();
		JsonNode before = story.page();

		JsonNode customer = ok(story.correctCustomer(" Maple Street Grill ", rightEmail.toUpperCase()));

		assertThat(customer.toString()).isEqualTo("{\"id\":" + story.customerId
				+ ",\"businessName\":\"Maple Street Grill\",\"businessType\":\"RESTAURANT\","
				+ "\"annualSales\":\"500000.00\",\"contactEmail\":\"" + rightEmail + "\"}");
		assertThat(text(ok(new TestBrowser(port).login(rightEmail, POLICYHOLDER_PASSWORD)), "customerName"))
			.isEqualTo("Maple Street Grill");
		error(new TestBrowser(port).login(story.email, POLICYHOLDER_PASSWORD), 401, "BAD_CREDENTIALS");
		assertThat(text(ok(story.customer.get("/api/auth/me")), "email")).as("someone who is still logged in")
			.isEqualTo(rightEmail);

		JsonNode page = story.page();
		assertThat(text(page.get("customer"), "businessName")).isEqualTo("Maple Street Grill");
		assertThat(page.get("account")).isEqualTo(before.get("account"));
		assertThat(page.get("documents")).as("signed documents keep the old name").isEqualTo(before.get("documents"));
		assertThat(html(story)).contains("Maple Street Diner").doesNotContain("Grill");
		assertThat(page.get("version").longValue()).isEqualTo(3);
	}

	@Test
	void aWaitingPolicyDocumentIsMadeAgainAndItsEnvelopeIsDropped() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026(AUTO);
		String oldEnvelope = story.envelope();
		String oldHtml = html(story);

		ok(story.correctCustomer("Maple Street Grill", rightEmail));

		assertThat(docusign.envelope(oldEnvelope).state().status()).isEqualTo(State.Status.CANCELLED);
		error(story.customer.post("/api/documents/" + story.documentId + "/sign", null), 409, "NOT_POSSIBLE_NOW");
		JsonNode documents = story.page().get("documents");
		assertThat(documents).extracting(each -> text(each.get("signature"), "status"))
			.containsExactly("PENDING", "CLOSED");
		assertThat(html(story)).as("only the name is different")
			.isEqualTo(oldHtml.replace("Maple Street Diner", "Maple Street Grill"));

		story.documentId = documents.get(0).get("id").longValue();
		String envelope = story.envelope();
		assertThat(docusign.envelope(envelope).signer()).isEqualTo(new Signer("Maple Street Grill", rightEmail));
		story.signed(docusign);
		assertThat(story.account()).isEqualTo("due 9125.00, credit 0.00, in progress 0.00");
	}

	/** Every policy gets its own event. Here one waits for an added coverage, and the other one is withdrawn. */
	@Test
	void allPoliciesOfTheCustomerFollow() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();
		ok(story.withdraw(0));
		long withdrawn = story.policyId;
		story.active();
		created(story.add(2, AUTO, "2026-06-15"));
		docusign.setDown(true);

		ok(story.correctCustomer("Maple Street Grill", story.email));

		docusign.reset();
		assertThat(jdbc.sql("""
				select e.policy_id || ' ' || e.reason || ' ' || (e.details -> 'businessName' ->> 'old') || ' '
					|| (e.details -> 'contactEmail' is null)
				from policy_events e join policies p on p.id = e.policy_id
				where p.customer_id = ? and e.type = 'CUSTOMER_CORRECTED' order by e.policy_id
				""").param(story.customerId).query(String.class).list())
			.containsExactly(withdrawn + " Typing mistake Maple Street Diner true",
					story.policyId + " Typing mistake Maple Street Diner true");
		assertThat(html(story)).contains("Maple Street Grill", "$1,825.00 x 200 / 365 days = $1,000.00");
		story.documentId = story.coverage(AUTO).get("documentId").longValue();
		story.signed(docusign);
		assertThat(story.account()).isEqualTo("due 1000.00, credit 0.00, in progress 0.00");
	}

	@Test
	void repeatingTheSameRequestGivesTheFirstAnswer() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();
		String path = "/api/customers/" + story.customerId + "/corrections";
		String body = "{\"businessName\":\"Maple Grill\",\"contactEmail\":\"" + rightEmail + "\",\"reason\":\"x\"}";
		String[] key = key();

		JsonNode first = ok(story.broker.post(path, body, key));

		assertThat(ok(story.broker.post(path, body, key))).isEqualTo(first);
		assertThat(story.version()).isEqualTo(1);
	}

	@Test
	void whatCannotBeCorrectedIsRefused() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();

		assertThat(error(story.correctCustomer("Maple Street Diner", BROKER_EMAIL), 409, "EMAIL_TAKEN"))
			.isEqualTo("This email already has a login.");
		assertThat(body(story.correctCustomer("Maple Street Diner", story.email), 400).get("fields").toString())
			.isEqualTo("{\"businessName\":\"Change the name or the email.\"}");
		assertThat(body(story.correctCustomer("Maple", "owner@maple"), 400).get("fields").toString())
			.isEqualTo("{\"contactEmail\":\"Enter a valid email.\"}");
		assertThat(body(story.broker.post("/api/customers/" + story.customerId + "/corrections", "{}", key()), 400)
			.get("fields")
			.propertyNames()).containsExactlyInAnyOrder("businessName", "contactEmail", "reason");
		assertThat(story.version()).isZero();
	}

	/** The newest document. */
	private static String html(ChangeStory story) {
		return text(ok(story.broker.get("/api/policies/" + story.policyId + "/documents")).get(0), "content");
	}

}
