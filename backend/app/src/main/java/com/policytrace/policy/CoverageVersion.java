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

	/** Why it was corrected. Empty on the first version. */
	private String reason;

	private Long replacesId;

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

	/** The version after a correction. */
	CoverageVersion replacedBy(LocalDate newDate, LocalDate today, Instant now, long broker, String why) {
		CoverageVersion next = new CoverageVersion(coverageId, newDate, today, now, broker);
		next.reason = why;
		next.replacesId = id;
		return next;
	}

	public Long getId() {
		return id;
	}

	public LocalDate getEffectiveDate() {
		return effectiveDate;
	}

}
