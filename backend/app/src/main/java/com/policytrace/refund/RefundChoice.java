package com.policytrace.refund;

import com.policytrace.web.ApiException;

/** One card for the whole amount, or the split that was shown. */
record RefundChoice(String cardId, Boolean split) {

	boolean wantsSplit() {
		if (Boolean.TRUE.equals(split) == (cardId != null)) {
			throw ApiException.invalid("cardId", "Choose a card.");
		}
		return cardId == null;
	}

}
