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

	/** Sends a part of a payment back. Asking again for the same attempt gives the same refund. */
	RefundState refund(RefundRequest request);

	/** Asks Stripe for the real state of a refund. */
	RefundState checkRefund(String refundId);

	/** For demo data: pays with a test card, without the page. Messages about it are OTHER. */
	Receipt payDemo(BigDecimal amount, TestCard card, String description);

	/** For demo data: sends a part of such a payment back. Messages about it are OTHER. */
	RefundState refundDemo(String paymentIntentId, BigDecimal amount);

	/** Stripe takes these only in its sandbox. */
	enum TestCard {

		VISA, MASTERCARD

	}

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
	 * @param partId our id, given to Stripe so its messages can be matched
	 * @param attempt when this attempt was saved. Sending a failed part again is a new attempt, so a new refund
	 */
	record RefundRequest(long partId, Instant attempt, String paymentIntentId, BigDecimal amount) {
	}

	/**
	 * @param refundId Stripe's id, or null when Stripe refused, so there is no refund
	 * @param failureReason for the customer, only when FAILED
	 */
	record RefundState(String refundId, Status status, String failureReason) {

		public enum Status {

			PROCESSING, SUCCEEDED, FAILED

		}

	}

	/**
	 * A message from Stripe. For PAGE_PAID and PAGE_CLOSED, ask {@link #check} for the details. CARD_DECLINED has
	 * only the payment id, not the session id. REFUND_CHANGED has only the refund, ask {@link #checkRefund}.
	 * Messages about pages and refunds made under another APP_URL are OTHER.
	 */
	record Message(String id, Type type, String sessionId, Long paymentId, String declineReason, RefundRef refund) {

		public enum Type {

			PAGE_PAID, PAGE_CLOSED, CARD_DECLINED, REFUND_CHANGED, OTHER

		}

		/** Which refund at Stripe, and which attempt to send which part it was. */
		public record RefundRef(String refundId, long partId, Instant attempt) {
		}

		public Message(String id, Type type, String sessionId, Long paymentId, String declineReason) {
			this(id, type, sessionId, paymentId, declineReason, null);
		}

		public Message(String id, RefundRef refund) {
			this(id, Type.REFUND_CHANGED, null, null, null, refund);
		}

	}

	class InvalidSignatureException extends RuntimeException {

		public InvalidSignatureException(String message) {
			super(message);
		}

	}

}
