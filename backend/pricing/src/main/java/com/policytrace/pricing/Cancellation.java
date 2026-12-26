package com.policytrace.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** The credits, and maybe a fee, when a policy is cancelled (SPEC 4.6). */
public record Cancellation(List<CoverageCredit> credits, Optional<Charge> fee, BigDecimal total) {

	/** One coverage that is charged on the policy. The id is only handed back, never used in the math. */
	public record Covered(long coverageId, BigDecimal yearlyPrice, LocalDate effectiveDate) {
	}

	public record CoverageCredit(long coverageId, Charge charge) {
	}

	/** @throws IllegalArgumentException when the date is before the start or after the end of the term */
	public static Cancellation of(Term term, LocalDate cancelledOn, CancelledBy cancelledBy, List<Covered> coverages) {
		throw new UnsupportedOperationException("Milestone 2");
	}

}
