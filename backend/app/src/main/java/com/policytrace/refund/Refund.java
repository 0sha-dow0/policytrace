package com.policytrace.refund;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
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

/** Giving back everything that is open on a policy. Its lines are reserved until it succeeds, fails or is closed. */
@Entity
@Table(name = "refunds")
public class Refund {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private Long policyId;

	/** Above zero. Never changes, just like the lines. */
	@Column(nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal amount;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private RefundStatus status;

	/** The ledger entries it settles. The amount is minus their sum. Hibernate refuses any change to them. */
	@Immutable
	@ElementCollection
	@CollectionTable(name = "refund_lines", joinColumns = @JoinColumn(name = "refund_id"))
	@Column(name = "ledger_entry_id", nullable = false)
	private Set<Long> lines = new HashSet<>();

	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	private Instant completedAt;

	/** Made at Stripe while demo data was loaded, so Stripe shows another date. */
	@Column(nullable = false)
	private boolean demo;

	protected Refund() {
	}

	Refund(long policyId, BigDecimal amount, Set<Long> lines, Instant now) {
		this.policyId = policyId;
		this.amount = amount;
		this.lines = new HashSet<>(lines);
		this.status = RefundStatus.WAITING_FOR_CARD;
		this.createdAt = now;
	}

	void markDemo() {
		demo = true;
	}

	void closed(Instant now) {
		status = RefundStatus.CLOSED;
		completedAt = now;
	}

	/** The parts decide. As long as some money moved, a failed part does not make the whole refund fail. */
	void follow(Collection<RefundPartStatus> parts, Instant now) {
		RefundStatus next = RefundStatus.PROCESSING;
		if (parts.stream().allMatch(part -> part == RefundPartStatus.SUCCEEDED)) {
			next = RefundStatus.SUCCEEDED;
		}
		else if (parts.stream().allMatch(part -> part == RefundPartStatus.FAILED)) {
			next = RefundStatus.FAILED;
		}
		if (next != status) {
			status = next;
			completedAt = next == RefundStatus.PROCESSING ? null : now;
		}
	}

	Long getId() {
		return id;
	}

	Long getPolicyId() {
		return policyId;
	}

	BigDecimal getAmount() {
		return amount;
	}

	RefundStatus getStatus() {
		return status;
	}

	Set<Long> getLines() {
		return lines;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	Instant getCompletedAt() {
		return completedAt;
	}

	boolean isDemo() {
		return demo;
	}

}
