package com.policytrace.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import com.policytrace.pricing.Calculation;
import com.policytrace.pricing.Charge;

/**
 * One saved money record. It never changes.
 *
 * @param coverageVersionId null for the early cancellation fee and its reversal, which belong to the whole policy
 * @param reversesId the entry that this one cancels, only for a REVERSAL
 * @param recordedOn the business date
 * @param recordedAt the real time
 */
public record LedgerEntry(long id, long policyId, Long coverageVersionId, long eventId, EntryType type,
		BigDecimal amount, Long reversesId, Calculation calculation, LocalDate recordedOn, Instant recordedAt) {

	public Charge charge() {
		return new Charge(amount, calculation);
	}

}
