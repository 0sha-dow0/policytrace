package com.policytrace.policy;

import java.math.BigDecimal;

import com.policytrace.pricing.AccountSummary;

/**
 * What a correction will do. The names are the contract with the frontend.
 *
 * @param creditAfter also what goes back as a refund when the policy is cancelled
 */
record CorrectionPreview(String coverageName, BigDecimal oldCharge, String oldFormula, BigDecimal newCharge,
		String newFormula, BigDecimal difference, BigDecimal amountDueAfter, BigDecimal creditAfter, String sentence,
		String basePriceFormula) {

	static CorrectionPreview of(Correction correction, AccountSummary after) {
		return new CorrectionPreview(correction.coverage().getName(), correction.oldCharge().amount(),
				correction.oldCharge().calculation().formula(), correction.newCharge().amount(),
				correction.newCharge().calculation().formula(), correction.difference(), after.unpaid(),
				after.owedBack(), correction.sentence(), correction.basePriceFormula());
	}

}
