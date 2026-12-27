package com.policytrace.policy;

/** What can happen to a policy, for its history. */
public enum EventType {

	ISSUED, WITHDRAWN, SIGNED, SIGNED_ON_PAPER, SIGNATURE_DECLINED, PAID, PAYMENT_DECLINED, PAYMENT_CLOSED,
	PAYMENT_SENT_BACK

}
