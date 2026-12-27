package com.policytrace.db;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.IntegrationTest;
import com.policytrace.ledger.TestPolicy;

/** What the database itself refuses about payments and signatures, whatever the Java code does. */
@IntegrationTest
class PaymentSchemaTest {

	@Autowired
	JdbcClient jdbc;

	TestPolicy policy;

	final String page = "cs_" + UUID.randomUUID();

	@BeforeEach
	void aPolicy() {
		policy = new TestPolicy(jdbc);
	}

	@Test
	void onlyOnePaymentCanBeUnderWayForAPolicy() {
		payment(policy, "PENDING", null);
		payment(policy, "FAILED", null);

		assertRefused(() -> payment(policy, "PENDING", null), "payments_one_pending");
		assertThatCode(() -> payment(new TestPolicy(jdbc), "PENDING", null)).doesNotThrowAnyException();
	}

	@Test
	void onlyOnePaymentPerPageCounts() {
		payment(policy, "FAILED", page);
		payment(policy, "SUCCEEDED", page);
		payment(policy, "FAILED", page);

		assertRefused(() -> payment(policy, "SUCCEEDED", page), "payments_one_page");
	}

	@ParameterizedTest
	@CsvSource({ "SIGNED, false, signatures_signed", "PENDING, true, signatures_signed", "LOST, false, status_check" })
	void aSigningTimeBelongsToASignedSignature(String status, boolean time, String constraint) {
		long document = jdbc.sql("""
				insert into documents (policy_id, event_id, type, title, content)
				values (?, ?, 'POLICY', 'Test', '') returning id
				""").params(policy.id, policy.event("ISSUED")).query(Long.class).single();

		assertRefused(() -> jdbc.sql("insert into signatures (document_id, status, method, signed_at) values (?, ?, 'PAPER', "
				+ (time ? "now()" : "null") + ")").params(document, status).update(), constraint);
	}

	private void payment(TestPolicy of, String status, String session) {
		jdbc.sql("insert into payments (policy_id, amount, status, stripe_session_id, created_at, completed_at)"
				+ " values (?, 1.00, ?, ?, now(), " + (status.equals("PENDING") ? "null" : "now()") + ")")
			.params(of.id, status, session)
			.update();
	}

	private static void assertRefused(Runnable insert, String constraint) {
		assertThatThrownBy(insert::run).isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining(constraint);
	}

}
