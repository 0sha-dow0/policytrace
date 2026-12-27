package com.policytrace.refund;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.policytrace.payment.PaymentGateway.RefundState;

/**
 * What goes back to one payment, so one refund at Stripe. Saved before Stripe is asked. Sending it again after it
 * failed starts a new attempt in the same row.
 */
@Entity
@Table(name = "refund_parts")
public class RefundPart {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private Long refundId;

	@Column(nullable = false, updatable = false)
	private Long paymentId;

	@Column(nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal amount;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private RefundPartStatus status;

	/** Empty until Stripe has answered. Also when Stripe refused, because then there is no refund. */
	private String stripeRefundId;

	private String failureReason;

	/** The start of this attempt. With the id it is the key at Stripe, so a new attempt is a new refund there. */
	@Column(nullable = false)
	private Instant createdAt;

	private Instant completedAt;

	protected RefundPart() {
	}

	RefundPart(long refundId, long paymentId, BigDecimal amount, Instant now) {
		this.refundId = refundId;
		this.paymentId = paymentId;
		this.amount = amount;
		startAttempt(now);
	}

	void startAttempt(Instant now) {
		status = RefundPartStatus.PROCESSING;
		stripeRefundId = null;
		failureReason = null;
		createdAt = now;
		completedAt = null;
	}

	boolean isAttempt(Instant attempt) {
		return createdAt.equals(attempt);
	}

	/**
	 * Answers can arrive late and in any order. A refund at Stripe only moves forward, so an older answer never
	 * replaces a newer one.
	 *
	 * @return false when this changes nothing
	 */
	boolean answered(RefundState state, Instant now) {
		if (state.refundId() != null) {
			stripeRefundId = state.refundId();
		}
		RefundPartStatus next = RefundPartStatus.valueOf(state.status().name());
		if (next.compareTo(status) <= 0) {
			return false;
		}
		status = next;
		failureReason = state.failureReason();
		completedAt = now;
		return true;
	}

	Long getId() {
		return id;
	}

	Long getRefundId() {
		return refundId;
	}

	Long getPaymentId() {
		return paymentId;
	}

	BigDecimal getAmount() {
		return amount;
	}

	RefundPartStatus getStatus() {
		return status;
	}

	String getStripeRefundId() {
		return stripeRefundId;
	}

	String getFailureReason() {
		return failureReason;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

}
