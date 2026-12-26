package com.policytrace.ledger;

/** The kinds of ledger entry (SPEC 4.2). The database allows the same names and checks the sign of each. */
public enum EntryType {

	PREMIUM, ENDORSEMENT, REVERSAL, REBILL, CANCELLATION_CREDIT, EARLY_CANCELLATION_FEE

}
