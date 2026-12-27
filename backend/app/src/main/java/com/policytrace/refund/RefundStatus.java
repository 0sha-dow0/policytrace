package com.policytrace.refund;

/** CLOSED: replaced before a card was chosen, because the amount changed. */
public enum RefundStatus {

	WAITING_FOR_CARD, PROCESSING, SUCCEEDED, FAILED, CLOSED

}
