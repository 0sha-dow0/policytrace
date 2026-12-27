package com.policytrace.signing;

/** CLOSED: it was not signed, and no longer has to be, because it was withdrawn or replaced. */
public enum SignatureStatus {

	PENDING, SIGNED, DECLINED, CLOSED

}
