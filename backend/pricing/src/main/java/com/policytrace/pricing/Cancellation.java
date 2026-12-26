package com.policytrace.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The credits, and maybe a fee, when a policy is cancelled (SPEC 4.6). The total is the sum of these lines, so it is
 * negative when money goes back to the customer.
 */
public record Cancellation(List<CoverageCredit> credits, Optional<Charge> fee, BigDecimal total) {

	private static final BigDecimal FEE_PERCENT = new BigDecimal("10");

	/** One coverage that is charged on the policy. The id is only handed back, never used in the math. */
	public record Covered(long coverageId, BigDecimal yearlyPrice, LocalDate effectiveDate) {

		public Covered {
			yearlyPrice = Money.notNegative(yearlyPrice, "The yearly price");
			Money.required(effectiveDate, "The effective date");
		}

	}

	public record CoverageCredit(long coverageId, Charge charge) {
	}

	public Cancellation {
		credits = List.copyOf(credits);
	}

	/** @throws IllegalArgumentException when the date is before the start or after the end of the term */
	public static Cancellation of(Term term, LocalDate cancelledOn, CancelledBy cancelledBy, List<Covered> coverages) {
		check(term, cancelledOn, cancelledBy, coverages);

		List<CoverageCredit> credits = new ArrayList<>();
		BigDecimal total = Money.ZERO;
		BigDecimal startedCredits = Money.ZERO;
		for (Covered coverage : coverages) {
			LocalDate unusedFrom = later(cancelledOn, coverage.effectiveDate());
			// On the end date no unused days are left.
			if (term.covers(unusedFrom)) {
				Charge credit = Charge.credit(Proration.of(coverage.yearlyPrice(), term, unusedFrom));
				if (credit.amount().signum() != 0) {
					credits.add(new CoverageCredit(coverage.coverageId(), credit));
					total = total.add(credit.amount());
					// Started: at least one day was used. On the start date of the policy nothing has started.
					if (coverage.effectiveDate().isBefore(cancelledOn)) {
						startedCredits = startedCredits.add(credit.calculation().result());
					}
				}
			}
		}
		Optional<Charge> fee = fee(cancelledBy, startedCredits);
		if (fee.isPresent()) {
			total = total.add(fee.get().amount());
		}
		return new Cancellation(credits, fee, total);
	}

	/** 10% of the rounded credits of started coverages, so anyone can check it by hand. No fee line of $0.00. */
	private static Optional<Charge> fee(CancelledBy cancelledBy, BigDecimal startedCredits) {
		if (cancelledBy == CancelledBy.INSURER) {
			return Optional.empty();
		}
		Charge fee = Charge.charge(Percentage.of(FEE_PERCENT, startedCredits));
		return fee.amount().signum() == 0 ? Optional.empty() : Optional.of(fee);
	}

	private static LocalDate later(LocalDate one, LocalDate other) {
		return one.isAfter(other) ? one : other;
	}

	private static void check(Term term, LocalDate cancelledOn, CancelledBy cancelledBy, List<Covered> coverages) {
		Money.required(term, "The policy term");
		Money.required(cancelledOn, "The cancellation date");
		Money.required(cancelledBy, "Who cancelled");
		Money.required(coverages, "The list of coverages");
		if (cancelledOn.isBefore(term.start()) || cancelledOn.isAfter(term.end())) {
			throw new IllegalArgumentException(
					cancelledOn + " is outside the policy term. A policy can be cancelled from " + term.start() + " to "
							+ term.end() + ".");
		}
		if (coverages.isEmpty()) {
			throw new IllegalArgumentException("A policy needs at least one coverage.");
		}
		coverages.forEach(coverage -> term.checkCovers(coverage.effectiveDate()));
		// The same coverage twice would give the money back twice.
		if (coverages.stream().map(Covered::coverageId).distinct().count() < coverages.size()) {
			throw new IllegalArgumentException("The same coverage is in the list twice.");
		}
	}

}
