package com.policytrace.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * An active policy for Jan 1, 2026 to Jan 1, 2027, written with SQL because no code issues policies yet. Each
 * test makes its own and leaves it behind, because ledger entries cannot be removed. It belongs to the demo
 * customer, so other tests still count the same customers and logins.
 */
public class TestPolicy {

	public final long id;

	private final JdbcClient jdbc;

	public TestPolicy(JdbcClient jdbc) {
		this.jdbc = jdbc;
		this.id = insert("""
				insert into policies (number, customer_id, status, start_date, end_date, limit_amount,
					base_annual_price, business_type, annual_sales, rate_per_thousand, limit_factor)
				values (?, (select min(id) from customers), 'ACTIVE', '2026-01-01', '2027-01-01', 1000000.00,
					3650.00, 'BAKERY', 500000.00, 7.30, 1.0)
				""", "TEST-" + UUID.randomUUID());
	}

	/** The $1,825.00 add-on. */
	public long addOn() {
		return coverage("HIRED_AUTO", new BigDecimal("1825.00"));
	}

	/** Another add-on of the same price, since a policy cannot have the same one twice. */
	public long secondAddOn() {
		return coverage("LIQUOR_LIABILITY", new BigDecimal("1825.00"));
	}

	public long coverage(String code, BigDecimal yearlyPrice) {
		return insert("""
				insert into coverages (policy_id, code, name, annual_price, status)
				values (?, ?, 'Test', ?, 'CONFIRMED')
				""", id, code, yearlyPrice);
	}

	/** Replaces the latest version, if there is one. */
	public long version(long coverageId, LocalDate effectiveDate) {
		return insert("""
				insert into coverage_versions (coverage_id, effective_date, recorded_on, recorded_at, recorded_by,
					replaces_id)
				values (?, ?, '2026-07-06', '2026-07-06T17:00:00Z', (select min(id) from users),
					(select max(id) from coverage_versions where coverage_id = ?))
				""", coverageId, effectiveDate, coverageId);
	}

	public long event(String type) {
		return insert("""
				insert into policy_events (policy_id, type, actor_id, recorded_on, recorded_at)
				values (?, ?, (select min(id) from users), '2026-07-06', '2026-07-06T17:00:00Z')
				""", id, type);
	}

	public long payment(String status, String amount, LedgerEntry... entries) {
		return transfer("payments", "payment_lines", status, amount, entries);
	}

	public long refund(String status, String amount, LedgerEntry... entries) {
		return transfer("refunds", "refund_lines", status, amount, entries);
	}

	/** Gives a payment or refund that is under way its final status. */
	public void finish(String table, long transferId, String status) {
		jdbc.sql("update " + table + " set status = ?, completed_at = now() where id = ?")
			.params(status, transferId)
			.update();
	}

	private long transfer(String table, String lines, String status, String amount, LedgerEntry... entries) {
		boolean underWay = List.of("PENDING", "WAITING_FOR_CARD", "PROCESSING").contains(status);
		long transfer = insert("insert into " + table + " (policy_id, amount, status, created_at, completed_at)"
				+ " values (?, ?, ?, now(), " + (underWay ? "null" : "now()") + ")", id, new BigDecimal(amount),
				status);
		for (LedgerEntry entry : entries) {
			jdbc.sql("insert into " + lines + " values (?, ?)").params(transfer, entry.id()).update();
		}
		return transfer;
	}

	private long insert(String sql, Object... params) {
		return jdbc.sql(sql + " returning id").params(params).query(Long.class).single();
	}

}
