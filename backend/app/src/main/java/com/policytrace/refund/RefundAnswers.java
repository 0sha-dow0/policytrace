package com.policytrace.refund;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.payment.PaymentGateway.Message;
import com.policytrace.payment.PaymentGateway.RefundState;
import com.policytrace.policy.EventType;
import com.policytrace.policy.Policies;
import com.policytrace.policy.PolicyEvents;

/**
 * Saves what Stripe says about a part of a refund. The answer to our request, a message and someone who opens the
 * refund all end here, in any order. Each takes the policy lock and then looks at the part again.
 */
@Component
class RefundAnswers {

	private final Policies policies;

	private final RefundRepository refunds;

	private final RefundPartRepository parts;

	private final PolicyEvents events;

	private final IntegrationLog log;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	RefundAnswers(Policies policies, RefundRepository refunds, RefundPartRepository parts, PolicyEvents events,
			IntegrationLog log, TransactionTemplate transaction, BusinessClock clock) {
		this.policies = policies;
		this.refunds = refunds;
		this.parts = parts;
		this.events = events;
		this.log = log;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * @param attempt which attempt this is about. If the part was sent again since, the answer is too old to matter
	 * @param message the message that made us ask, or null
	 */
	void save(long partId, Instant attempt, RefundState state, Message message) {
		transaction.executeWithoutResult(status -> {
			policies.lock(parts.findPolicyId(partId).orElseThrow());
			if (message != null && !log.received(IntegrationLog.STRIPE, message.type().name(), message.id(),
					"Refund part " + partId)) {
				return;
			}
			RefundPart part = parts.findById(partId).orElseThrow();
			if (part.isAttempt(attempt) && part.answered(state, clock.shownTime())) {
				follow(part);
			}
		});
	}

	private void follow(RefundPart part) {
		Refund refund = refunds.findById(part.getRefundId()).orElseThrow();
		List<RefundPart> all = parts.findByRefundIdOrderById(refund.getId());
		refund.follow(all.stream().map(RefundPart::getStatus).toList(), clock.shownTime());
		if (part.getStatus() == RefundPartStatus.FAILED) {
			Map<String, Object> details = new HashMap<>(
					Map.of("refund", refund.getId(), "part", part.getId(), "amount", part.getAmount()));
			// Sending the part again gives it a new id. This one is kept here. There is none when Stripe refused.
			if (part.getStripeRefundId() != null) {
				details.put("stripeRefund", part.getStripeRefundId());
			}
			event(refund, EventType.REFUND_FAILED, part.getFailureReason(), details);
		}
		if (refund.getStatus() == RefundStatus.SUCCEEDED) {
			event(refund, EventType.REFUND_SUCCEEDED, null,
					Map.of("refund", refund.getId(), "amount", refund.getAmount()));
		}
	}

	private void event(Refund refund, EventType type, String reason, Map<String, ?> details) {
		events.byService(refund.getPolicyId(), type, IntegrationLog.STRIPE, reason, details);
	}

}
