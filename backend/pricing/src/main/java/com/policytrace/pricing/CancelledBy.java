package com.policytrace.pricing;

/** Who asked to cancel. Only a customer's request can carry the early cancellation fee (SPEC 4.6). */
public enum CancelledBy {

	INSURER, CUSTOMER

}
