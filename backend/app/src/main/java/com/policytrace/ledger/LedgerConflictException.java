package com.policytrace.ledger;

/** The entries do not allow this, or no longer do, for example because someone else was faster. */
public class LedgerConflictException extends RuntimeException {

	public LedgerConflictException(String message) {
		super(message);
	}

}
