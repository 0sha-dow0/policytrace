package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import com.policytrace.policy.CoverageRepository.WithVersion;
import com.policytrace.pricing.Charge;

/**
 * One correction, worked out from what is saved now but not saved yet. The preview and the real change both come
 * from here.
 *
 * @param effectiveDate from when the coverage applies now. The same as before when only the price was wrong
 * @param sentence what the customer reads
 * @param details the old and new values, for the history
 * @param basePriceFormula how the new yearly price is calculated. Only for a price correction
 * @param saveInputs saves the corrected values themselves
 * @param post adds the reversal and the new charge to the ledger
 */
public record Correction(EventType type, WithVersion current, LocalDate effectiveDate, Charge oldCharge, Charge newCharge,
		BigDecimal difference, String sentence, Map<String, ?> details, String basePriceFormula, Runnable saveInputs,
		Posting post) {

	interface Posting {

		void to(long newVersionId, long eventId, LocalDate today);

	}

	/** False when the inputs were wrong but the price is still right, for example for a few cents of sales. */
	boolean changesCharge() {
		return difference.signum() != 0;
	}

	Coverage coverage() {
		return current.coverage();
	}

	static Map<String, Object> change(Object before, Object after) {
		return Map.of("old", before, "new", after);
	}

}
