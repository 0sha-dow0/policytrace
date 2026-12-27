package com.policytrace.signing;

/** CLOSED: it was not signed, and no longer has to be, because the policy was withdrawn. */
public enum SignatureStatus {

	PENDING, SIGNED, DECLINED, CLOSED

}
