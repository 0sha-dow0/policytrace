package com.policytrace.signing;

import static com.policytrace.Story.change;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.signing.SigningGateway.Signer;
import com.policytrace.signing.SigningGateway.State;

@IntegrationTest
class SigningTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	JdbcClient jdbc;

	@AfterEach
	void docusignWorksAgain() {
		docusign.reset();
	}

	@Test
	void signingConfirmsAndChargesEveryCoverageOnce() {
		Story story = new Story(port).issued("HIRED_AUTO");
		String envelope = story.envelope();
		assertThat(docusign.envelope(envelope).signer()).isEqualTo(new Signer("Maple Street Diner", story.email));
		assertThat(docusign.envelope(envelope).returnUrl())
			.isEqualTo("http://localhost:5173/documents/" + story.documentId + "/signed");
		docusign.set(envelope, State.Status.SIGNED);
		assertThat(story.status()).as("signed at DocuSign, but nobody asked yet").isEqualTo("AWAITING_SIGNATURE");

		JsonNode answer = ok(story.refreshSignature(story.customer));

		assertThat(answer.toString()).isEqualTo(
				"{\"status\":\"SIGNED\",\"policyId\":" + story.policyId + ",\"policyStatus\":\"AWAITING_PAYMENT\"}");
		JsonNode page = story.page();
		assertThat(page.get("version").longValue()).isEqualTo(1);
		assertThat(page.get("coverages")).extracting(coverage -> coverage.get("status").stringValue())
			.containsOnly("CONFIRMED");
		assertThat(page.get("openLines")).extracting(line -> line.get("type").stringValue() + " "
				+ line.get("coverageName").stringValue() + " " + line.get("amount").stringValue())
			.containsExactly("PREMIUM General liability 7300.00", "PREMIUM Hired and non-owned auto 1825.00");
		assertThat(page.get("account").toString())
			.isEqualTo("{\"amountDue\":\"9125.00\",\"credit\":\"0.00\",\"inProgress\":\"0.00\",\"tooSmallToPay\":false}");
		assertThat(signature(page).get("method").stringValue()).isEqualTo("DOCUSIGN");
		assertThat(Instant.parse(signature(page).get("signedAt").stringValue()))
			.isEqualTo(docusign.envelope(envelope).state().signedAt());
	}

	/** Also when the broker presses refresh, the customer is the one who signed. */
	@Test
	void theHistoryNamesTheCustomerAndTheEnvelope() {
		Story story = new Story(port).issued();
		String envelope = story.envelope();
		docusign.set(envelope, State.Status.SIGNED);

		ok(story.refreshSignature(story.broker));

		assertThat(jdbc.sql("""
				select u.email || ' ' || (e.details ->> 'service') || ' ' || (e.details ->> 'envelope')
				from policy_events e join users u on u.id = e.actor_id where e.policy_id = ? and e.type = 'SIGNED'
				""").param(story.policyId).query(String.class).list())
			.containsExactly(story.email + " service:docusign " + envelope);
	}

	@Test
	void askingBeforeTheCustomerSignedChangesNothing() {
		Story story = new Story(port).issued();
		assertThat(ok(story.refreshSignature(story.broker)).get("status").stringValue()).as("never sent")
			.isEqualTo("PENDING");
		story.envelope();

		assertThat(ok(story.refreshSignature(story.customer)).get("status").stringValue()).isEqualTo("PENDING");
		assertThat(story.version()).isZero();
	}

	@Test
	void askingAgainAfterSigningChargesNothingMore() {
		Story story = new Story(port).issued().signed(docusign);
		JsonNode before = story.page();
		docusign.setDown(true);

		assertThat(ok(story.refreshSignature(story.customer)).get("status").stringValue()).isEqualTo("SIGNED");
		assertThat(story.page()).isEqualTo(before);
	}

	@Test
	void pressingSignAgainUsesTheSameEnvelope() {
		Story story = new Story(port).issued();

		assertThat(story.envelope()).isEqualTo(story.envelope());
	}

	/** The customer signed, but closed the tab before coming back. */
	@Test
	void pressingSignAfterSigningSavesTheSignatureAndGoesOn() {
		Story story = new Story(port).issued("HIRED_AUTO");
		docusign.set(story.envelope(), State.Status.SIGNED);
		String path = "/api/documents/" + story.documentId + "/sign";

		assertThat(ok(story.customer.post(path, null)).toString()).isEqualTo("{\"status\":\"SIGNED\",\"url\":null}");

		JsonNode page = story.page();
		assertThat(page.get("status").stringValue()).isEqualTo("AWAITING_PAYMENT");
		assertThat(page.get("openLines")).hasSize(2);
		assertThat(ok(story.customer.post(path, null)).get("status").stringValue()).as("and again")
			.isEqualTo("SIGNED");
		assertThat(story.page()).isEqualTo(page);
	}

	@Test
	void signAnswersWithTheStatusAndTheAddress() {
		Story story = new Story(port).issued();

		JsonNode link = ok(story.customer.post("/api/documents/" + story.documentId + "/sign", null));

		assertThat(link.propertyNames()).containsExactly("status", "url");
		assertThat(link.get("status").stringValue()).isEqualTo("PENDING");
		assertThat(link.get("url").stringValue()).startsWith("http://localhost:5173/api/fake/docusign/envelope-");
	}

	/** For example after DocuSign cleaned up its sandbox. */
	@Test
	void anEnvelopeThatDocusignDoesNotKnowIsReplaced() {
		Story story = new Story(port).issued();
		story.envelope();
		jdbc.sql("update signatures set envelope_id = 'lost-' || id where document_id = ?")
			.param(story.documentId)
			.update();

		story.signed(docusign);

		assertThat(story.status()).isEqualTo("AWAITING_PAYMENT");
	}

	@Test
	void afterDecliningTheCustomerCanStartAgainWithANewEnvelope() {
		Story story = new Story(port).issued();
		String declined = story.envelope();
		docusign.set(declined, State.Status.DECLINED);

		assertThat(ok(story.refreshSignature(story.customer)).toString()).isEqualTo("{\"status\":\"DECLINED\",\"policyId\":"
				+ story.policyId + ",\"policyStatus\":\"AWAITING_SIGNATURE\"}");
		assertThat(jdbc.sql("""
				select u.email from policy_events e join users u on u.id = e.actor_id
				where e.policy_id = ? and e.type = 'SIGNATURE_DECLINED'
				""").param(story.policyId).query(String.class).list()).containsExactly(story.email);

		assertThat(story.envelope()).isNotEqualTo(declined);
		assertThat(signature(story.page()).get("status").stringValue()).isEqualTo("PENDING");
		story.signed(docusign);
		assertThat(story.status()).isEqualTo("AWAITING_PAYMENT");
	}

	/** Declined or cancelled at DocuSign without us knowing. Pressing Sign still just works. */
	@ParameterizedTest
	@EnumSource(names = { "DECLINED", "CANCELLED" })
	void anEnvelopeThatCannotBeSignedAnyMoreIsReplaced(State.Status status) {
		Story story = new Story(port).issued();
		String old = story.envelope();
		docusign.set(old, status);

		assertThat(story.envelope()).isNotEqualTo(old);
		assertThat(signature(story.page()).get("status").stringValue()).isEqualTo("PENDING");
	}

	@Test
	void whenDocusignIsDownNothingChangesAndPaperStillWorks() {
		Story story = new Story(port).issued();
		story.envelope();
		JsonNode before = story.page();
		docusign.setDown(true);

		assertThat(error(story.customer.post("/api/documents/" + story.documentId + "/sign", null), 502,
				"DOCUSIGN_UNAVAILABLE"))
			.isEqualTo("DocuSign did not answer. Nothing was changed. Please try again.");
		error(story.refreshSignature(story.customer), 502, "DOCUSIGN_UNAVAILABLE");
		assertThat(story.page()).isEqualTo(before);

		ok(story.signOnPaper(story.broker, 0));
		assertThat(story.status()).isEqualTo("AWAITING_PAYMENT");
	}

	@Test
	void paperHasTheSameEffectAndNamesTheBrokerAndTheReason() {
		Story story = new Story(port).issued("HIRED_AUTO");

		JsonNode page = ok(story.signOnPaper(story.broker, 0));

		assertThat(page).isEqualTo(story.page());
		assertThat(page.get("version").longValue()).isEqualTo(1);
		assertThat(signature(page).get("status").stringValue()).isEqualTo("SIGNED");
		assertThat(signature(page).get("method").stringValue()).isEqualTo("PAPER");
		assertThat(page.get("account").get("amountDue").stringValue()).isEqualTo("9125.00");
		assertThat(jdbc.sql("""
				select u.email || ': ' || e.reason from policy_events e join users u on u.id = e.actor_id
				where e.policy_id = ? and e.type = 'SIGNED_ON_PAPER'
				""").param(story.policyId).query(String.class).list())
			.containsExactly(IntegrationTest.BROKER_EMAIL + ": Test reason");
	}

	@Test
	void paperAlsoWorksAfterTheCustomerDeclined() {
		Story story = new Story(port).issued();
		docusign.set(story.envelope(), State.Status.DECLINED);
		ok(story.refreshSignature(story.customer));

		ok(story.signOnPaper(story.broker, 0));

		assertThat(story.status()).isEqualTo("AWAITING_PAYMENT");
	}

	@Test
	void paperIsRefusedForAnOldVersionASignedDocumentOrWithoutAReason() {
		Story story = new Story(port).issued().signed(docusign);
		JsonNode before = story.page();

		assertThat(error(story.signOnPaper(story.broker, 0), 409, "POLICY_CHANGED"))
			.isEqualTo("This policy changed since you opened it. Please reload.");
		assertThat(error(story.signOnPaper(story.broker, 1), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("This document is already signed.");
		String path = "/api/documents/" + story.documentId + "/paper-signature";
		for (String body : List.of("{\"version\":1}", "{\"version\":1,\"reason\":\"  \"}", "{\"reason\":\"x\"}")) {
			error(story.broker.post(path, body, key()), 400, "VALIDATION_FAILED");
		}
		error(story.broker.post(path, change(1)), 400, "IDEMPOTENCY_KEY_MISSING");
		assertThat(story.page()).isEqualTo(before);
	}

	/** DocuSign's answer arrives after the broker recorded a paper signature. The first one counts. */
	@Test
	void aLateAnswerFromDocusignDoesNotSignTwice() {
		Story story = new Story(port).issued();
		docusign.set(story.envelope(), State.Status.SIGNED);
		TestBrowser broker = new TestBrowser(story.broker);
		docusign.beforeAnswer(action -> ok(story.signOnPaper(broker, 0)));

		ok(story.refreshSignature(story.customer));

		assertThat(signature(story.page()).get("method").stringValue()).isEqualTo("PAPER");
		assertThat(story.page().get("openLines")).hasSize(1);
	}

	/** DocuSign has the document, but we stopped before saving its id. Nobody has the link, so nothing is lost. */
	@Test
	void aStopRightAfterSendingLeavesAPolicyThatCanStillBeSigned() {
		Story story = new Story(port).issued();
		docusign.beforeAnswer(action -> {
			throw new IllegalStateException("The server stopped");
		});
		error(story.customer.post("/api/documents/" + story.documentId + "/sign", null), 500, "INTERNAL_ERROR");
		docusign.reset();

		story.signed(docusign);

		assertThat(story.page().get("openLines")).hasSize(1);
	}

	private static JsonNode signature(JsonNode page) {
		return page.get("documents").get(0).get("signature");
	}

}
