package com.policytrace.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import com.policytrace.payment.PaymentGateway.Receipt;

/** One attempt to pay everything that is open on a policy. While it is PENDING, its lines are reserved. */
@Entity
@Table(name = "payments")
public class Payment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private Long policyId;

	/** Never changes, just like the lines. The customer pays exactly what was reserved. */
	@Column(nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal amount;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PaymentStatus status;

	/** The ledger entries it settles. The amount is their sum. Hibernate refuses any change to them. */
	@Immutable
	@ElementCollection
	@CollectionTable(name = "payment_lines", joinColumns = @JoinColumn(name = "payment_id"))
	@Column(name = "ledger_entry_id", nullable = false)
	private Set<Long> lines = new HashSet<>();

	/** The page at Stripe. Empty until Stripe has answered. */
	private String stripeSessionId;

	/** The money at Stripe. Only there once it has arrived. */
	private String stripePaymentIntentId;

	private String cardBrand;

	private String cardLast4;

	private String cardFingerprint;

	private String failureReason;

	/** Stripe finds the page again by the id and this time, so it never changes either. */
	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	private Instant completedAt;

	/** Made at Stripe while demo data was loaded, so Stripe shows another date. */
	@Column(nullable = false)
	private boolean demo;

	protected Payment() {
	}

	Payment(long policyId, BigDecimal amount, Set<Long> lines, Instant now) {
		this.policyId = policyId;
		this.amount = amount;
		this.lines = new HashSet<>(lines);
		this.status = PaymentStatus.PENDING;
		this.createdAt = now;
	}

	/** A declined card gets its own row. The page stays open, so the payment itself stays PENDING. */
	Payment declinedCard(String reason, Instant now) {
		Payment attempt = new Payment(policyId, amount, lines, now);
		attempt.stripeSessionId = stripeSessionId;
		attempt.end(PaymentStatus.FAILED, reason, now);
		return attempt;
	}

	Payment markDemo() {
		demo = true;
		return this;
	}

	void pageOpened(String sessionId) {
		stripeSessionId = sessionId;
	}

	void succeeded(Receipt receipt, Instant now) {
		keep(receipt);
		end(PaymentStatus.SUCCEEDED, null, now);
	}

	void failed(String reason, Instant now) {
		end(PaymentStatus.FAILED, reason, now);
	}

	void closed(String reason, Instant now) {
		end(PaymentStatus.CLOSED, reason, now);
	}

	/** The money arrived, but it was not needed and has been sent back. */
	void sentBack(Receipt receipt, String reason, Instant now) {
		keep(receipt);
		end(PaymentStatus.CLOSED, reason, now);
	}

	/** True when this money is already on our row, either as paid or as sent back. */
	boolean has(Receipt receipt) {
		return receipt.paymentIntentId().equals(stripePaymentIntentId);
	}

	boolean isPending() {
		return status == PaymentStatus.PENDING;
	}

	private void keep(Receipt receipt) {
		stripePaymentIntentId = receipt.paymentIntentId();
		cardBrand = receipt.cardBrand();
		cardLast4 = receipt.cardLast4();
		cardFingerprint = receipt.cardFingerprint();
	}

	private void end(PaymentStatus result, String reason, Instant now) {
		status = result;
		failureReason = reason;
		completedAt = now;
	}

	public Long getId() {
		return id;
	}

	public Long getPolicyId() {
		return policyId;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public PaymentStatus getStatus() {
		return status;
	}

	public String getStripeSessionId() {
		return stripeSessionId;
	}

	/** The money at Stripe, for a refund. */
	public String getStripePaymentIntentId() {
		return stripePaymentIntentId;
	}

	/** The same for every payment with one card. Never shown to anyone. */
	public String getCardFingerprint() {
		return cardFingerprint;
	}

	public String getCardBrand() {
		return cardBrand;
	}

	public String getCardLast4() {
		return cardLast4;
	}

	public String getFailureReason() {
		return failureReason;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getCompletedAt() {
		return completedAt;
	}

	public boolean isDemo() {
		return demo;
	}

}
