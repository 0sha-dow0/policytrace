package com.policytrace.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;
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
		return insert("""
				insert into coverages (policy_id, code, name, annual_price, status)
				values (?, 'HIRED_AUTO', 'Hired and non-owned auto', 1825.00, 'CONFIRMED')
				""", id);
	}

	public long version(long coverageId, LocalDate effectiveDate) {
		return insert("""
				insert into coverage_versions (coverage_id, effective_date, recorded_on, recorded_at, recorded_by)
				values (?, ?, '2026-07-06', '2026-07-06T17:00:00Z', (select min(id) from users))
				""", coverageId, effectiveDate);
	}

	public long event(String type) {
		return insert("""
				insert into policy_events (policy_id, type, actor_id, recorded_on, recorded_at)
				values (?, ?, (select min(id) from users), '2026-07-06', '2026-07-06T17:00:00Z')
				""", id, type);
	}

	public void payment(String status, String amount, LedgerEntry... entries) {
		long payment = insert("insert into payments (policy_id, amount, status) values (?, ?, ?)", id,
				new BigDecimal(amount), status);
		for (LedgerEntry entry : entries) {
			jdbc.sql("insert into payment_lines values (?, ?)").params(payment, entry.id()).update();
		}
	}

	public void refund(String status, String amount, LedgerEntry... entries) {
		long refund = insert("insert into refunds (policy_id, amount, status) values (?, ?, ?)", id,
				new BigDecimal(amount), status);
		for (LedgerEntry entry : entries) {
			jdbc.sql("insert into refund_lines values (?, ?)").params(refund, entry.id()).update();
		}
	}

	private long insert(String sql, Object... params) {
		return jdbc.sql(sql + " returning id").params(params).query(Long.class).single();
	}

}
