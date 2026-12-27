package com.policytrace.payment;

import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.payment.PaymentGateway.Message;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.payment.PaymentGateway.Receipt;
import com.policytrace.policy.EventType;
import com.policytrace.policy.Policies;
import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyEvents;
import com.policytrace.policy.PolicyStatus;

/**
 * Saves what Stripe says about a payment. The message from Stripe, the returning customer, a second click and a
 * withdrawal all end here, in any order and maybe at the same moment. Each takes the policy lock and then looks at
 * the payment again, so the result is always one payment.
 */
@Component
class StripeAnswers {

	private final PaymentGateway gateway;

	private final Policies policies;

	private final PaymentRepository payments;

	private final PolicyEvents events;

	private final IntegrationLog log;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	StripeAnswers(PaymentGateway gateway, Policies policies, PaymentRepository payments, PolicyEvents events,
			IntegrationLog log, TransactionTemplate transaction, BusinessClock clock) {
		this.gateway = gateway;
		this.policies = policies;
		this.payments = payments;
		this.events = events;
		this.log = log;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * @param closedReason what the customer reads when the page turns out to be closed
	 * @param message the message that made us ask, or null
	 */
	void save(long paymentId, PageState page, String closedReason, Message message) {
		boolean mayKeep = transaction.execute(status -> saveUnlessUnwanted(paymentId, page, closedReason, message));
		if (!mayKeep) {
			// If we stop after this line, or the message comes twice, Stripe is asked again. It sends the money
			// back only once.
			gateway.sendBack(page.receipt().paymentIntentId());
			transaction.executeWithoutResult(status -> saveSentBack(paymentId, page.receipt(), message));
		}
	}

	/** The page stays open for another card, so the payment stays PENDING. The failed try gets its own row. */
	void saveDeclinedCard(long paymentId, Message message) {
		transaction.executeWithoutResult(status -> {
			lockPolicyOf(paymentId);
			Payment payment = payments.findById(paymentId).orElseThrow();
			if (isNew(message, paymentId)) {
				String reason = message.declineReason() == null ? "The card was declined." : message.declineReason();
				event(payments.save(payment.declinedCard(reason, clock.now())), EventType.PAYMENT_DECLINED, reason);
			}
		});
	}

	/** @return false for money we must not keep. Then nothing is saved yet, because it has to go back first */
	private boolean saveUnlessUnwanted(long paymentId, PageState page, String closedReason, Message message) {
		Policy policy = lockPolicyOf(paymentId);
		Payment payment = payments.findById(paymentId).orElseThrow();
		boolean newMoney = page.status() == PageState.Status.PAID && !payment.has(page.receipt());
		if (newMoney && (!payment.isPending() || policy.getStatus() == PolicyStatus.WITHDRAWN)) {
			return false;
		}
		if (!isNew(message, paymentId)) {
			return true;
		}
		if (newMoney) {
			checkAmount(payment, page.receipt());
			payment.succeeded(page.receipt(), clock.shownTime());
			policy.paid();
			event(payment, EventType.PAID, null);
		}
		else if (page.status() == PageState.Status.CLOSED && payment.isPending()) {
			payment.closed(closedReason, clock.now());
			event(payment, EventType.PAYMENT_CLOSED, closedReason);
		}
		return true;
	}

	private void saveSentBack(long paymentId, Receipt receipt, Message message) {
		Policy policy = lockPolicyOf(paymentId);
		Payment payment = payments.findById(paymentId).orElseThrow();
		// Two messages about the same money can both have sent it back. Only the first one is saved.
		if (isNew(message, paymentId) && !payment.has(receipt)) {
			String reason = whyUnwanted(policy) + " The whole amount was sent back to your card.";
			payment.sentBack(receipt, reason, clock.now());
			event(payment, EventType.PAYMENT_SENT_BACK, reason);
		}
	}

	private String whyUnwanted(Policy policy) {
		if (policy.getStatus() == PolicyStatus.WITHDRAWN) {
			return "The policy was withdrawn before this payment arrived.";
		}
		return payments.existsByPolicyIdAndStatus(policy.getId(), PaymentStatus.SUCCEEDED) ? "You had already paid."
				: "This payment page was already closed.";
	}

	/** Cannot happen, because the page is made with our amount and checked. If it does, nothing is saved. */
	private static void checkAmount(Payment payment, Receipt receipt) {
		if (receipt.amount().compareTo(payment.getAmount()) != 0) {
			throw new IllegalStateException("Stripe reports " + receipt.amount() + " for payment " + payment.getId()
					+ ", but our amount is " + payment.getAmount() + ".");
		}
	}

	/** Everyone who changes a payment holds this lock, so the payment is always read after it. */
	private Policy lockPolicyOf(long paymentId) {
		return policies.lock(payments.findPolicyId(paymentId).orElseThrow());
	}

	/** False when this message arrived before. It is noted in the same transaction as what it changes. */
	private boolean isNew(Message message, long paymentId) {
		return message == null || log.received(IntegrationLog.STRIPE, message.type().name(), message.id(),
				"Payment " + paymentId);
	}

	private void event(Payment payment, EventType type, String reason) {
		events.byService(payment.getPolicyId(), type, IntegrationLog.STRIPE, reason,
				Map.of("payment", payment.getId(), "amount", payment.getAmount()));
	}

}
