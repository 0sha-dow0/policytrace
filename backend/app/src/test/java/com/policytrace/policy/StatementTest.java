package com.policytrace.policy;

import static com.policytrace.ChangeStory.AUTO;
import static com.policytrace.ChangeStory.text;
import static com.policytrace.Story.created;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.ChangeStory;
import com.policytrace.InJuly2026;
import com.policytrace.Story;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;

import tools.jackson.databind.JsonNode;

/** LedgerRandomTest checks the balance over many histories. This is about what people read. */
@InJuly2026
class StatementTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@Autowired
	JdbcClient jdbc;

	@Test
	void theLinesAreExactlyAsInTheContract() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15").allPaid();
		ok(story.correctDate(AUTO, story.version(), "2026-06-08"));

		JsonNode statement = story.statement();

		assertThat(statement).isEqualTo(ok(story.customer.get("/api/policies/" + story.policyId + "/statement")));
		JsonNode lines = statement.get("lines");
		long charge = lines.get(2).get("id").longValue();
		long payment = lines.get(3).get("id").longValue();
		assertThat(lines.get(2)).isEqualTo(Story.JSON.readTree("""
				{ "kind": "ENTRY", "id": %d, "date": "2026-07-06", "type": "ENDORSEMENT",
				  "title": "Hired and non-owned auto", "effectiveDate": "2026-06-15", "amount": "1000.00",
				  "formula": "$1,825.00 x 200 / 365 days = $1,000.00", "reversesId": null,
				  "settledBy": { "kind": "PAYMENT", "id": %d }, "reason": null, "balance": "1000.00",
				  "stripeId": null, "demo": false }
				""".formatted(charge, payment)));
		assertThat(lines.get(3)).isEqualTo(Story.JSON.readTree("""
				{ "kind": "PAYMENT", "id": %d, "date": "2026-07-06", "type": null,
				  "title": "Payment, Visa ending in 4242", "effectiveDate": null, "amount": "-1000.00",
				  "formula": null, "reversesId": null, "settledBy": null, "reason": null, "balance": "0.00",
				  "stripeId": "pi_fake_%d", "demo": false }
				""".formatted(payment, payment)));
		assertThat(lines.get(4)).isEqualTo(Story.JSON.readTree("""
				{ "kind": "ENTRY", "id": %d, "date": "2026-07-06", "type": "REVERSAL",
				  "title": "Hired and non-owned auto", "effectiveDate": "2026-06-15", "amount": "-1000.00",
				  "formula": "$1,825.00 x 200 / 365 days = $1,000.00", "reversesId": %d, "settledBy": null,
				  "reason": "Wrong date entered", "balance": "-1000.00",
				  "stripeId": null, "demo": false }
				""".formatted(lines.get(4).get("id").longValue(), charge)));
		assertThat(text(lines.get(5), "effectiveDate")).isEqualTo("2026-06-08");
	}

	/** The reason is about how it was signed, not about the charge. */
	@Test
	void aChargeDoesNotShowTheReasonOfAPaperSignature() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();
		ok(story.signOnPaper(story.broker, 0));
		story.paid(stripe);
		story.documentId = created(story.add(story.version(), AUTO, "2026-06-15")).get("documents").get(0).get("id").longValue();
		ok(story.signOnPaper(story.broker, story.version()));
		ok(story.correctDate(AUTO, story.version(), "2026-06-08"));

		assertThat(story.statement().get("lines")).extracting(line -> text(line, "type") + ": " + text(line, "reason"))
			.containsExactly("PREMIUM: null", "null: null", "ENDORSEMENT: null", "REVERSAL: Wrong date entered",
					"REBILL: Wrong date entered");
	}

	@Test
	void failedAttemptsAreNotInItAndOpenPaymentsStillCount() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).issued2026();
		assertThat(story.statement().toString()).isEqualTo("{\"lines\":[],\"balance\":\"0.00\"}");
		story.signed(docusign);
		story.pressPay();

		JsonNode statement = story.statement();

		assertThat(statement.get("lines")).hasSize(1);
		assertThat(text(statement, "balance")).as("due 0.00, in progress 7300.00").isEqualTo("7300.00");
	}

	/** Written with SQL, because this part of the app only reads refunds. */
	@Test
	void aRefundNamesEveryCardItWentTo() {
		ChangeStory story = new ChangeStory(port, docusign, stripe).active().added(AUTO, "2026-06-15").allPaid();
		ok(story.correctDate(AUTO, story.version(), "2026-06-20"));
		jdbc.sql("update payments set card_brand = 'mastercard', card_last4 = '4444' where policy_id = ? and amount = 1000")
			.param(story.policyId)
			.update();
		jdbc.sql("""
				with refund as (
					insert into refunds (policy_id, amount, status, created_at, completed_at)
					values (:policy, 25.00, 'SUCCEEDED', '2026-07-07T17:00:00Z', '2026-07-07T17:00:00Z') returning id),
				lines as (
					insert into refund_lines select refund.id, e.id from refund, ledger_entries e
					where e.policy_id = :policy and e.type in ('REVERSAL', 'REBILL'))
				insert into refund_parts (refund_id, payment_id, amount, status, created_at, completed_at)
				select refund.id, p.id, 12.50, 'SUCCEEDED', now(), now() from refund, payments p
				where p.policy_id = :policy order by p.id
				""").param("policy", story.policyId).update();

		JsonNode statement = story.statement();

		JsonNode refund = statement.get("lines").get(6);
		assertThat(text(refund, "title")).isEqualTo("Refund, Visa ending in 4242 and Mastercard ending in 4444");
		assertThat(text(refund, "amount")).isEqualTo("25.00");
		assertThat(text(refund, "balance")).isEqualTo("0.00");
		assertThat(statement.get("lines").get(5).get("settledBy").toString())
			.isEqualTo("{\"kind\":\"REFUND\",\"id\":" + refund.get("id") + "}");
		assertThat(text(statement, "balance")).isEqualTo("0.00");
	}

}
