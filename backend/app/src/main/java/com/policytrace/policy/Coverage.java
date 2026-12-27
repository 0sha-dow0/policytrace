package com.policytrace.policy;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One part of what a policy covers, with its yearly price. The first one is the general liability cover. */
@Entity
@Table(name = "coverages")
public class Coverage {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private Long policyId;

	@Column(nullable = false)
	private String code;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false, precision = 12, scale = 2)
	private BigDecimal annualPrice;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private CoverageStatus status;

	protected Coverage() {
	}

	Coverage(long policyId, String code, String name, BigDecimal annualPrice) {
		this.policyId = policyId;
		this.code = code;
		this.name = name;
		this.annualPrice = annualPrice;
		this.status = CoverageStatus.AWAITING_SIGNATURE;
	}

	public void confirm() {
		status = CoverageStatus.CONFIRMED;
	}

	/** Only for the main cover, after a correction of the sales, the business type or the limit. */
	void setAnnualPrice(BigDecimal annualPrice) {
		this.annualPrice = annualPrice;
	}

	public void withdraw() {
		status = CoverageStatus.WITHDRAWN;
	}

	public Long getId() {
		return id;
	}

	/** The general liability cover. It starts with the policy, and its price comes from the sales. */
	public boolean isMainCover() {
		return code.equals(Quote.MAIN_COVER);
	}

	public String getCode() {
		return code;
	}

	public String getName() {
		return name;
	}

	public BigDecimal getAnnualPrice() {
		return annualPrice;
	}

	public CoverageStatus getStatus() {
		return status;
	}

}
