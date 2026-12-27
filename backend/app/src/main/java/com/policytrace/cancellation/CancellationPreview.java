package com.policytrace.cancellation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.policytrace.pricing.Cancellation;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.Total;

/**
 * What cancelling does to the money. Also the content of the cancellation document. The credits, the fee and what
 * was unpaid add up to the amount.
 *
 * @param fee null when there is none
 * @param unpaid what was open before cancelling. Below zero when it was a credit
 * @param amount never below zero. The result says in which direction it goes
 */
record CancellationPreview(LocalDate cancelledOn, CancelledBy cancelledBy, List<Credit> credits, Fee fee,
		BigDecimal unpaid, Result result, BigDecimal amount) {

	enum Result {

		REFUND, DUE, NOTHING

	}

	record Credit(String coverageName, BigDecimal amount, String formula) {
	}

	record Fee(BigDecimal amount, String formula) {
	}

	static CancellationPreview of(LocalDate cancelledOn, CancelledBy cancelledBy, Cancellation cancellation,
			BigDecimal unpaid, Map<Long, String> coverageNames) {
		BigDecimal total = Total.of(List.of(unpaid, cancellation.total()));
		List<Credit> credits = cancellation.credits()
			.stream()
			.map(credit -> new Credit(coverageNames.get(credit.coverageId()), credit.charge().amount(),
					formula(credit.charge())))
			.toList();
		Fee fee = cancellation.fee().map(charge -> new Fee(charge.amount(), formula(charge))).orElse(null);
		return new CancellationPreview(cancelledOn, cancelledBy, credits, fee, unpaid, result(total), total.abs());
	}

	private static Result result(BigDecimal total) {
		return switch (total.signum()) {
			case -1 -> Result.REFUND;
			case 1 -> Result.DUE;
			default -> Result.NOTHING;
		};
	}

	private static String formula(Charge charge) {
		return charge.calculation().formula();
	}

}
