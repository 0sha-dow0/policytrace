package com.policytrace.policy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.policytrace.ledger.EntryType;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.pricing.Total;

/**
 * What a correction will do. The names are the contract with the frontend. What was open before, the difference and
 * the two changes to the cancellation add up to what is due or credited afterwards.
 *
 * @param openBefore below zero for a credit, also one that a refund has already reserved
 * @param cancellationCreditChange below zero when more is given back
 * @param cancellationFeeChange above zero when the fee is higher
 * @param creditAfter also what goes back as a refund when the policy is cancelled
 */
record CorrectionPreview(String coverageName, BigDecimal oldCharge, String oldFormula, BigDecimal newCharge,
		String newFormula, BigDecimal openBefore, BigDecimal difference, BigDecimal cancellationCreditChange,
		BigDecimal cancellationFeeChange, BigDecimal amountDueAfter, BigDecimal creditAfter, String sentence,
		String basePriceFormula) {

	/**
	 * @param entries all entries, in the order they were saved
	 * @param entriesBefore how many there were before the correction
	 */
	static CorrectionPreview of(Correction correction, AccountSummary before, AccountSummary after,
			List<LedgerEntry> entries, int entriesBefore) {
		return new CorrectionPreview(correction.coverage().getName(), correction.oldCharge().amount(),
				correction.oldCharge().calculation().formula(), correction.newCharge().amount(),
				correction.newCharge().calculation().formula(), before.balance(), correction.difference(),
				change(EntryType.CANCELLATION_CREDIT, entries, entriesBefore),
				change(EntryType.EARLY_CANCELLATION_FEE, entries, entriesBefore), after.unpaid(), after.owedBack(),
				correction.sentence(), correction.basePriceFormula());
	}

	/** The sum of the new entries of this type and of the new reversals of such entries. */
	private static BigDecimal change(EntryType type, List<LedgerEntry> entries, int entriesBefore) {
		Set<Long> ofType = entries.stream()
			.filter(entry -> entry.type() == type)
			.map(LedgerEntry::id)
			.collect(Collectors.toSet());
		return Total.of(entries.stream()
			.skip(entriesBefore)
			.filter(entry -> ofType.contains(entry.type() == EntryType.REVERSAL ? entry.reversesId() : entry.id()))
			.map(LedgerEntry::amount)
			.toList());
	}

}
