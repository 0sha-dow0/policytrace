package com.policytrace.refund;

/** In the order one refund at Stripe can go through them. A refund that succeeded can still fail days later. */
public enum RefundPartStatus {

	PROCESSING, SUCCEEDED, FAILED

}
