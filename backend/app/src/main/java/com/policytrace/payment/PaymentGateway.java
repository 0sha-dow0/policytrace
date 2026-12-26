package com.policytrace.payment;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Everything the app asks of Stripe. No Stripe class appears outside the implementation. Tests use a fake.
 *
 * <p>Each call may throw a ServiceUnavailableException.
 */
public interface PaymentGateway {

	/** Opens Stripe's payment page for one payment. Asking again for the same payment gives the same page. */
	Page open(PageRequest request);

	/** Asks Stripe for the real state of a page. */
	PageState check(String sessionId);

	/** Asks Stripe to close a page. The answer is PAID when the customer was faster. */
	PageState close(String sessionId);

	/** Sends a whole payment back, for a customer who paid twice. Safe to repeat. */
	void sendBack(String paymentIntentId);

	/**
	 * Reads a message from Stripe after checking its signature.
	 *
	 * @throws InvalidSignatureException when it was not sent by Stripe
	 */
	Message read(String body, String signature);

	/**
	 * @param paymentId our id, given to Stripe so its messages can be matched
	 * @param createdAt when our payment was saved. Tells apart payments with the same id from a recreated database
	 * @param description what the customer pays for, shown on the page
	 * @param returnUrl where the customer comes back to, after paying or going back
	 */
	record PageRequest(long paymentId, Instant createdAt, BigDecimal amount, String description,
			String customerEmail, String returnUrl) {
	}

	record Page(String sessionId, String url) {
	}

	/** The url is only there while the page is OPEN. The receipt is only there when it is PAID. */
	record PageState(Status status, String url, Receipt receipt) {

		public enum Status {

			OPEN, PAID, CLOSED

		}

	}

	record Receipt(String paymentIntentId, BigDecimal amount, String cardBrand, String cardLast4,
			String cardFingerprint) {
	}

	/**
	 * A message from Stripe. For PAGE_PAID and PAGE_CLOSED, ask {@link #check} for the details. CARD_DECLINED has
	 * only the payment id, not the session id. Messages about pages opened under another APP_URL are OTHER.
	 */
	record Message(String id, Type type, String sessionId, Long paymentId, String declineReason) {

		public enum Type {

			PAGE_PAID, PAGE_CLOSED, CARD_DECLINED, OTHER

		}

	}

	class InvalidSignatureException extends RuntimeException {

		public InvalidSignatureException(String message) {
			super(message);
		}

	}

}
