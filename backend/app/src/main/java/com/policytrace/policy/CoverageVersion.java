package com.policytrace.policy;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** When a coverage takes effect. Never changed: a new date is a new version. */
@Entity
@Table(name = "coverage_versions")
public class CoverageVersion {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private Long coverageId;

	@Column(nullable = false)
	private LocalDate effectiveDate;

	@Column(nullable = false)
	private LocalDate recordedOn;

	@Column(nullable = false)
	private Instant recordedAt;

	@Column(nullable = false)
	private Long recordedBy;

	protected CoverageVersion() {
	}

	CoverageVersion(long coverageId, LocalDate effectiveDate, LocalDate recordedOn, Instant recordedAt,
			long recordedBy) {
		this.coverageId = coverageId;
		this.effectiveDate = effectiveDate;
		this.recordedOn = recordedOn;
		this.recordedAt = recordedAt;
		this.recordedBy = recordedBy;
	}

	public Long getId() {
		return id;
	}

	public LocalDate getEffectiveDate() {
		return effectiveDate;
	}

}
