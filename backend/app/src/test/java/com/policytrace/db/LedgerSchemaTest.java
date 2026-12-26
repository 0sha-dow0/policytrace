package com.policytrace.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.IntegrationTest;
import com.policytrace.ledger.TestPolicy;

/** What the database itself refuses, whatever the Java code does. Only SQL here, no ledger code. */
@IntegrationTest
class LedgerSchemaTest {

	static final String CALCULATION = """
			{ "kind": "PRORATION", "yearlyPrice": "1825.00", "days": 200, "termDays": 365,
			  "from": "2026-06-15", "to": "2027-01-01", "unrounded": "1000.0000000000", "result": "1000.00" }
			""";

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transaction;

	TestPolicy policy;

	long coverageId;

	long versionId;

	long eventId;

	long entryId;

	@BeforeEach
	void aPolicyWithOneCharge() {
		policy = new TestPolicy(jdbc);
		coverageId = policy.addOn();
		versionId = policy.version(coverageId, LocalDate.of(2026, 6, 15));
		eventId = policy.event("COVERAGE_ADDED");
		entryId = insertEntry("ENDORSEMENT", "1000.00", versionId, null);
	}

	@ParameterizedTest
	@ValueSource(strings = { "update ledger_entries set amount = 1.00 where id = :id",
			"update ledger_entries set recorded_on = recorded_on where id = :id",
			"delete from ledger_entries where id = :id", "truncate ledger_entries cascade",
			// Through the tables it refers to.
			"truncate policies cascade", "truncate policy_events cascade", "truncate customers cascade" })
	void entriesCannotBeChangedOrRemoved(String sql) {
		String before = entryAsText();

		assertThatThrownBy(() -> run(sql.replace(":id", String.valueOf(entryId))))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("Ledger entries are never changed or removed")
			.hasMessageContaining("Add a new entry instead.");

		assertThat(entryAsText()).isEqualTo(before);
	}

	/**
	 * A command on a parent table also reaches ledger_entries, but fires only its row triggers. The failed
	 * transaction takes the parent table away again.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "update p set amount = 1.00", "delete from p", "truncate p cascade" })
	void entriesCannotBeChangedThroughAParentTable(String sql) {
		String before = entryAsText();

		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			run("create table p (like ledger_entries)");
			run("alter table ledger_entries inherit p");
			run(sql);
		})).isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("Ledger entries are never changed or removed");

		assertThat(entryAsText()).isEqualTo(before);
	}

	/** Refused by the foreign keys, because none of them deletes along. */
	@ParameterizedTest
	@CsvSource({ "policies", "policy_events", "coverage_versions" })
	void whatAnEntryBelongsToCannotBeDeleted(String table) {
		long id = switch (table) {
			case "policies" -> policy.id;
			case "policy_events" -> eventId;
			default -> versionId;
		};
		String before = entryAsText();

		assertThatThrownBy(() -> run("delete from " + table + " where id = " + id))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("foreign key");

		assertThat(entryAsText()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource({ "PREMIUM, -1.00", "PREMIUM, 0.00", "ENDORSEMENT, -1.00", "ENDORSEMENT, 0.00", "REBILL, -1.00",
			"REBILL, 0.00", "EARLY_CANCELLATION_FEE, -1.00", "EARLY_CANCELLATION_FEE, 0.00",
			"CANCELLATION_CREDIT, 1.00", "CANCELLATION_CREDIT, 0.00", "REVERSAL, 0.00" })
	void theWrongSignIsRefused(String type, String amount) {
		Long version = type.equals("EARLY_CANCELLATION_FEE") ? null : versionId;
		Long reverses = type.equals("REVERSAL") ? entryId : null;

		assertRefused("ledger_entries_sign", () -> insertEntry(type, amount, version, reverses));
	}

	@Test
	void onlyAReversalPointsToAnotherEntryAndItAlwaysDoes() {
		assertRefused("ledger_entries_reverses", () -> insertEntry("REVERSAL", "-1000.00", versionId, null));
		assertRefused("ledger_entries_reverses", () -> insertEntry("REBILL", "1035.00", versionId, entryId));
	}

	@Test
	void anEntryIsReversedAtMostOnce() {
		insertEntry("REVERSAL", "-1000.00", versionId, entryId);

		assertRefused("ledger_entries_reverses_id_key",
				() -> insertEntry("REVERSAL", "-1000.00", versionId, entryId));
	}

	@Test
	void onlyTheFeeAndItsReversalHaveNoCoverageVersion() {
		for (String type : new String[] { "PREMIUM", "ENDORSEMENT", "REBILL" }) {
			assertRefused("ledger_entries_coverage", () -> insertEntry(type, "1.00", null, null));
		}
		assertRefused("ledger_entries_coverage", () -> insertEntry("CANCELLATION_CREDIT", "-1.00", null, null));
		assertRefused("ledger_entries_coverage",
				() -> insertEntry("EARLY_CANCELLATION_FEE", "1.00", versionId, null));

		long fee = insertEntry("EARLY_CANCELLATION_FEE", "138.00", null, null);
		assertThatCode(() -> insertEntry("REVERSAL", "-138.00", null, fee)).doesNotThrowAnyException();
	}

	@Test
	void anUnknownEntryTypeIsRefused() {
		assertRefused("ledger_entries_type_check", () -> insertEntry("DISCOUNT", "1.00", versionId, null));
	}

	@Test
	void anEntryNeedsItsActionAndItsCalculation() {
		assertRefused("event_id", () -> run("""
				insert into ledger_entries (policy_id, coverage_version_id, type, amount, calculation, recorded_on,
					recorded_at)
				values (%d, %d, 'PREMIUM', 1.00, '{}', '2026-07-06', now())
				""".formatted(policy.id, versionId)));
		assertRefused("calculation", () -> run("""
				insert into ledger_entries (policy_id, coverage_version_id, event_id, type, amount, recorded_on,
					recorded_at)
				values (%d, %d, %d, 'PREMIUM', 1.00, '2026-07-06', now())
				""".formatted(policy.id, versionId, eventId)));
	}

	/** Each column accepts exactly the values of the contract. */
	@ParameterizedTest
	@CsvSource({ "policies, status, AWAITING_SIGNATURE AWAITING_PAYMENT ACTIVE CANCELLED EXPIRED WITHDRAWN",
			"policies, business_type, SHOP BAKERY RESTAURANT",
			"coverages, code, GENERAL_LIABILITY HIRED_AUTO LIQUOR_LIABILITY",
			"coverages, status, AWAITING_SIGNATURE CONFIRMED WITHDRAWN" })
	void onlyTheKnownWordsAreAccepted(String table, String column, String allowed) {
		String update = "update " + table + " set " + column + " = '%s' where "
				+ (table.equals("policies") ? "id = " : "policy_id = ") + policy.id;

		for (String word : allowed.split(" ")) {
			assertThat(run(update.formatted(word))).as(word).isEqualTo(1);
		}
		assertRefused(table + "_" + column + "_check", () -> run(update.formatted("UNKNOWN")));
	}

	@Test
	void theCancelDateAndWhoCancelledComeTogether() {
		String update = "update policies set cancelled_on = %s, cancelled_by = %s where id = " + policy.id;

		assertRefused("policies_cancelled", () -> run(update.formatted("'2026-10-01'", "null")));
		assertRefused("policies_cancelled", () -> run(update.formatted("null", "'INSURER'")));
		assertRefused("policies_cancelled_by_check", () -> run(update.formatted("'2026-10-01'", "'BROKER'")));
		assertThat(run(update.formatted("'2026-10-01'", "'INSURER'"))).isEqualTo(1);
		assertThat(run(update.formatted("'2026-10-01'", "'CUSTOMER'"))).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "start_date", "start_date - 1" })
	void aPolicyEndsAfterItStarts(String endDate) {
		assertRefused("policies_dates",
				() -> run("update policies set end_date = " + endDate + " where id = " + policy.id));
	}

	/** Also lists every status that the contract allows. */
	@ParameterizedTest
	@CsvSource({ "payments, PENDING, true", "payments, SUCCEEDED, false", "payments, FAILED, false",
			"payments, CLOSED, false", "refunds, WAITING_FOR_CARD, true", "refunds, PROCESSING, true",
			"refunds, SUCCEEDED, false", "refunds, FAILED, false", "refunds, CLOSED, false" })
	void aPaymentOrRefundHasAnEndTimeOnceItIsOver(String table, String status, boolean underWay) {
		String right = underWay ? "null" : "now()";
		String wrong = underWay ? "now()" : "null";

		assertThat(insertTransfer(table, "1.00", status, "now()", right)).isEqualTo(1);
		assertRefused(table + "_completed", () -> insertTransfer(table, "1.00", status, "now()", wrong));
	}

	@ParameterizedTest
	@ValueSource(strings = { "payments", "refunds" })
	void wrongPaymentsAndRefundsAreRefused(String table) {
		assertRefused(table + "_status_check", () -> insertTransfer(table, "1.00", "UNKNOWN", "now()", "now()"));
		assertRefused(table + "_amount_check", () -> insertTransfer(table, "0.00", "FAILED", "now()", "now()"));
		assertRefused(table + "_amount_check", () -> insertTransfer(table, "-1.00", "FAILED", "now()", "now()"));
		assertRefused("created_at", () -> insertTransfer(table, "1.00", "FAILED", "null", "now()"));
	}

	@Test
	void aPolicyNumberIsUsedOnce() {
		TestPolicy other = new TestPolicy(jdbc);

		assertRefused("policies_number_key", () -> run("""
				update policies set number = (select number from policies where id = %d) where id = %d
				""".formatted(policy.id, other.id)));
	}

	@Test
	void anEventHasExactlyOneAuthor() {
		String person = "(select min(id) from users)";

		assertThat(insertEvent(person, "null")).isEqualTo(1);
		assertThat(insertEvent("null", "'service:stripe'")).isEqualTo(1);
		assertRefused("policy_events_author", () -> insertEvent("null", "null"));
		assertRefused("policy_events_author", () -> insertEvent(person, "'service:stripe'"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "stripe", "service:", "service:Stripe", "SERVICE:stripe", "robot:stripe",
			" service:stripe", "service:stripe ", "service:stripe docusign", "service:stripe\n", "" })
	void aWrongServiceTagIsRefused(String tag) {
		assertRefused("policy_events_actor_service_check", () -> insertEvent("null", "'" + tag + "'"));
	}

	@Test
	void aCoverageVersionIsReplacedOnce() {
		String replace = """
				insert into coverage_versions (coverage_id, effective_date, recorded_on, recorded_at, recorded_by,
					replaces_id)
				values (%d, '2026-06-08', '2026-07-06', now(), (select min(id) from users), %d)
				""".formatted(coverageId, versionId);
		run(replace);

		assertRefused("coverage_versions_replaces_id_key", () -> run(replace));
	}

	@Test
	void aLineIsLinkedToTheSamePaymentOnce() {
		policy.payment("PENDING", "1000.00");
		String link = "insert into payment_lines select id, %d from payments where policy_id = %d".formatted(entryId,
				policy.id);
		run(link);

		assertRefused("payment_lines_pkey", () -> run(link));
	}

	private void assertRefused(String rule, Runnable statement) {
		assertThatThrownBy(statement::run).isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining(rule);
	}

	private int insertEvent(String actorId, String actorService) {
		return run("""
				insert into policy_events (policy_id, type, actor_id, actor_service, recorded_on, recorded_at)
				values (%d, 'TEST', %s, %s, '2026-07-06', now())
				""".formatted(policy.id, actorId, actorService));
	}

	private int insertTransfer(String table, String amount, String status, String createdAt, String completedAt) {
		return run("insert into %s (policy_id, amount, status, created_at, completed_at) values (%d, %s, '%s', %s, %s)"
			.formatted(table, policy.id, amount, status, createdAt, completedAt));
	}

	private int run(String sql) {
		return jdbc.sql(sql).update();
	}

	private String entryAsText() {
		return jdbc.sql("select e::text from ledger_entries e where id = ?")
			.param(entryId)
			.query(String.class)
			.single();
	}

	private long insertEntry(String type, String amount, Long version, Long reverses) {
		return jdbc.sql("""
				insert into ledger_entries (policy_id, coverage_version_id, event_id, type, amount, reverses_id,
					calculation, recorded_on, recorded_at)
				values (:policyId, :version, :eventId, :type, cast(:amount as numeric), :reverses,
					cast(:calculation as jsonb), '2026-07-06', now())
				returning id
				""")
			.param("policyId", policy.id)
			.param("version", version)
			.param("eventId", eventId)
			.param("type", type)
			.param("amount", amount)
			.param("reverses", reverses)
			.param("calculation", CALCULATION)
			.query(Long.class)
			.single();
	}

}
