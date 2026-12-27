package com.policytrace.reconciliation;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.payment.PaymentStatus;
import com.policytrace.refund.RefundPartStatus;

/** The payments and refunds that Stripe should know. Only reads. */
@Component
class OurRecords {

	/**
	 * PENDING with a page, SUCCEEDED, or CLOSED because the money was not needed and went back.
	 *
	 * @param stripeId the page while it is PENDING, otherwise the money
	 * @param date when the money arrived, or when the page was opened
	 * @param refunds the parts of refunds that take from this payment
	 */
	record OurPayment(long id, long policyId, String policyNumber, String customer, Instant date, boolean demo,
			PaymentStatus status, BigDecimal amount, String stripeId, List<OurRefund> refunds) {
	}

	/**
	 * A part of a refund, so one refund at Stripe.
	 *
	 * @param stripeId null when we never heard Stripe's answer
	 * @param attempt with the id, this is how Stripe's refund names our part
	 */
	record OurRefund(long id, long paymentId, Instant date, boolean demo, RefundPartStatus status, BigDecimal amount,
			String stripeId, Instant attempt) {
	}

	private final JdbcClient jdbc;

	OurRecords(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Newest first. Both lists are from the same moment, so every refund finds its payment. */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	List<OurPayment> read() {
		Map<Long, List<OurRefund>> refunds = refunds().stream().collect(Collectors.groupingBy(OurRefund::paymentId));
		return jdbc.sql("""
				select p.id, p.policy_id, o.number, c.business_name, coalesce(p.completed_at, p.created_at) as date, p.demo,
					p.status, p.amount,
					case when p.status = 'PENDING' then p.stripe_session_id else p.stripe_payment_intent_id end as stripe_id
				from payments p
				join policies o on o.id = p.policy_id
				join customers c on c.id = o.customer_id
				where p.status = 'SUCCEEDED'
					or p.status = 'PENDING' and p.stripe_session_id is not null
					or p.status = 'CLOSED' and p.stripe_payment_intent_id is not null
				order by p.id desc
				""")
			.query((rs, row) -> new OurPayment(rs.getLong("id"), rs.getLong("policy_id"), rs.getString("number"),
					rs.getString("business_name"), instant(rs, "date"), rs.getBoolean("demo"),
					PaymentStatus.valueOf(rs.getString("status")), rs.getBigDecimal("amount"), rs.getString("stripe_id"),
					refunds.getOrDefault(rs.getLong("id"), List.of())))
			.list();
	}

	/** Without the parts that Stripe refused, because then there is no refund. */
	private List<OurRefund> refunds() {
		return jdbc.sql("""
				select t.id, t.payment_id, coalesce(t.completed_at, t.created_at) as date, r.demo, t.status, t.amount,
					t.stripe_refund_id, t.created_at
				from refund_parts t
				join refunds r on r.id = t.refund_id
				where t.status <> 'FAILED' or t.stripe_refund_id is not null
				order by t.id desc
				""")
			.query((rs, row) -> new OurRefund(rs.getLong("id"), rs.getLong("payment_id"), instant(rs, "date"),
					rs.getBoolean("demo"), RefundPartStatus.valueOf(rs.getString("status")), rs.getBigDecimal("amount"),
					rs.getString("stripe_refund_id"), instant(rs, "created_at")))
			.list();
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, OffsetDateTime.class).toInstant();
	}

}
