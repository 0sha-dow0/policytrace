package com.policytrace.refund;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.integrationlog.IntegrationEvents;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.payment.OneAtATime;
import com.policytrace.payment.PaymentGateway;
import com.policytrace.payment.PaymentGateway.Message;
import com.policytrace.payment.PaymentGateway.RefundRequest;
import com.policytrace.payment.PaymentGateway.RefundState;
import com.policytrace.payment.PaymentRepository;
import com.policytrace.policy.EventType;
import com.policytrace.policy.Policies;
import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyEvents;
import com.policytrace.policy.PolicyPage;
import com.policytrace.policy.PolicyStatus;
import com.policytrace.policy.PolicyViews;
import com.policytrace.pricing.RefundPlan;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/**
 * Sending money back through Stripe. The pattern is always the same: save the parts, ask Stripe without a
 * transaction open, save the answer. After a stop anywhere in between, opening the refund does the rest.
 */
@Service
public class RefundService {

	private static final Logger logger = LoggerFactory.getLogger(RefundService.class);

	/** A part to ask Stripe about. The refund id is null when we never heard Stripe's answer. */
	private record ToAsk(RefundRequest request, String stripeRefundId) {
	}

	private final PaymentGateway gateway;

	private final RefundAnswers answers;

	private final OneAtATime oneAtATime;

	private final Policies policies;

	private final Ledger ledger;

	private final RefundRequests requests;

	private final RefundCards cards;

	private final RefundRepository refunds;

	private final RefundPartRepository parts;

	private final PaymentRepository payments;

	private final RefundViews views;

	private final PolicyViews policyViews;

	private final PolicyEvents events;

	private final IntegrationEvents log;

	private final IdempotencyKeys keys;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	RefundService(PaymentGateway gateway, RefundAnswers answers, OneAtATime oneAtATime, Policies policies,
			Ledger ledger, RefundRequests requests, RefundCards cards, RefundRepository refunds,
			RefundPartRepository parts, PaymentRepository payments, RefundViews views, PolicyViews policyViews,
			PolicyEvents events, IntegrationEvents log, IdempotencyKeys keys, TransactionTemplate transaction,
			BusinessClock clock) {
		this.gateway = gateway;
		this.answers = answers;
		this.oneAtATime = oneAtATime;
		this.policies = policies;
		this.ledger = ledger;
		this.requests = requests;
		this.cards = cards;
		this.refunds = refunds;
		this.parts = parts;
		this.payments = payments;
		this.views = views;
		this.policyViews = policyViews;
		this.events = events;
		this.log = log;
		this.keys = keys;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * The broker gives the whole open credit back now, instead of leaving it for the next bill. On a cancelled policy
	 * this is for a refund that failed, so the customer can choose another card.
	 */
	PolicyPage approveCredit(AppUser broker, long policyId, long version, RequestKey key) {
		return keys.once(key, HttpStatus.OK, PolicyPage.class, () -> {
			Policy policy = policies.lock(broker, policyId);
			policy.checkVersion(version);
			if (policy.getStatus() != PolicyStatus.ACTIVE && policy.getStatus() != PolicyStatus.CANCELLED) {
				throw ApiException.notPossibleNow("Only the credit of an active or cancelled policy can be refunded.");
			}
			requests.checkNoneIsBeingSent(policyId);
			if (ledger.summary(policyId).credit().signum() == 0) {
				throw ApiException.notPossibleNow("There is no open credit to refund.");
			}
			long event = events.byPerson(policyId, EventType.CREDIT_REFUND_APPROVED, broker.id(), null, Map.of());
			// Only when an older refund failed late, so its credit is open beside a request that waits for a card.
			requests.closeWaiting(policyId, event);
			requests.start(policyId, event);
			policies.newVersion(policy, version);
			return policyViews.page(policy);
		});
	}

	RefundCards.View cards(AppUser customer, long refundId) {
		policyOf(customer, refundId);
		return transaction.execute(status -> {
			Refund refund = refunds.findById(refundId).orElseThrow();
			checkWaiting(refund);
			return cards.view(refund);
		});
	}

	/** The customer has chosen. From here on the money is on its way, also when Stripe does not answer now. */
	RefundViews.View confirm(AppUser customer, long refundId, RefundChoice choice, RequestKey key) {
		long policyId = policyOf(customer, refundId);
		return oneAtATime.run(policyId, () -> {
			keys.once(key, HttpStatus.OK, RefundViews.View.class, () -> {
				policies.lock(customer, policyId);
				Refund refund = refunds.findById(refundId).orElseThrow();
				checkWaiting(refund);
				List<RefundPart> planned = cards.plan(refund, choice)
					.stream()
					.map(part -> new RefundPart(refundId, part.paymentId(), part.amount(), clock.now()))
					.toList();
				follow(refund, parts.saveAllAndFlush(planned));
				events.byPerson(policyId, EventType.REFUND_CONFIRMED, customer.id(), null,
						Map.of("refund", refundId, "amount", refund.getAmount()));
				return views.one(refundId);
			});
			return sendAndView(refundId);
		});
	}

	/**
	 * For demo data: saves a refund that was made at Stripe before. It went to the first payment of the policy.
	 *
	 * @throws IllegalStateException when it is not exactly what the customer gets back now
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void saveDemo(AppUser customer, long policyId, BigDecimal amount, RefundState state) {
		policies.lock(policyId);
		Refund refund = refunds.findOpen(policyId).orElseThrow();
		if (refund.getAmount().compareTo(amount) != 0) {
			throw new IllegalStateException(
					"Stripe sent back " + amount + ", but our refund is " + refund.getAmount() + ".");
		}
		refund.markDemo();
		RefundPart part = parts.saveAndFlush(new RefundPart(refund.getId(),
				payments.findSuccessful(policyId).getFirst().getId(), amount, clock.shownTime()));
		follow(refund, List.of(part));
		events.byPerson(policyId, EventType.REFUND_CONFIRMED, customer.id(), null,
				Map.of("refund", refund.getId(), "amount", amount));
		answers.save(part.getId(), part.getCreatedAt(), state, null);
	}

	/** Sends the parts that failed again. Each becomes a new refund at Stripe. */
	RefundViews.View retry(AppUser user, long refundId, RequestKey key) {
		long policyId = policyOf(user, refundId);
		return oneAtATime.run(policyId, () -> {
			keys.once(key, HttpStatus.OK, RefundViews.View.class, () -> {
				policies.lock(user, policyId);
				Refund refund = refunds.findById(refundId).orElseThrow();
				List<RefundPart> all = parts.findByRefundIdOrderById(refundId);
				List<RefundPart> failed = all.stream()
					.filter(part -> part.getStatus() == RefundPartStatus.FAILED)
					.toList();
				if (failed.isEmpty()) {
					throw ApiException.notPossibleNow("No part of this refund has failed.");
				}
				checkStillRight(refund, failed);
				failed.forEach(part -> part.startAttempt(clock.now()));
				follow(refund, all);
				return views.one(refundId);
			});
			return sendAndView(refundId);
		});
	}

	/** One refund. While it is under way, Stripe is asked first. That also finishes what a stop left behind. */
	RefundViews.View view(AppUser user, long refundId) {
		long policyId = policyOf(user, refundId);
		if (!underWay(refundId).isEmpty()) {
			oneAtATime.run(policyId, () -> {
				askStripe(refundId);
				return null;
			});
		}
		return views.one(refundId);
	}

	/**
	 * For the comparison with Stripe: the same as opening the refund, but for one part. It also asks about a part that
	 * has succeeded, because that can still fail days later, and the message about it can get lost.
	 */
	public void checkAtStripe(long partId) {
		long policyId = parts.findPolicyId(partId).orElseThrow(ApiException::notFound);
		oneAtATime.run(policyId, () -> {
			RefundPart part = parts.findById(partId).orElseThrow();
			// Nothing comes after a failure at Stripe.
			if (part.getStatus() != RefundPartStatus.FAILED) {
				askStripe(toAsk(part));
			}
			return null;
		});
	}

	/** Handles a message whose signature was checked. After an error nothing is saved, so Stripe sends it again. */
	public void receive(Message message) {
		Message.RefundRef about = message.refund();
		if (parts.findById(about.partId()).filter(part -> part.isAttempt(about.attempt())).isEmpty()) {
			log.ignored(IntegrationLog.STRIPE, message.type().name(), message.id(), "Not about a refund we know");
			return;
		}
		// The message itself can be old. What counts is what Stripe says now.
		answers.save(about.partId(), about.attempt(), gateway.checkRefund(about.refundId()), message);
	}

	private RefundViews.View sendAndView(long refundId) {
		try {
			askStripe(refundId);
		}
		catch (ServiceUnavailableException e) {
			// The parts are saved, so nothing is lost. Whoever opens the refund next sends the rest.
			logger.warn("Refund {} is not complete yet, because Stripe did not answer", refundId, e);
		}
		return views.one(refundId);
	}

	/** Sends what Stripe may not have yet and asks about the rest. Can stop anywhere and be repeated. */
	private void askStripe(long refundId) {
		underWay(refundId).forEach(this::askStripe);
	}

	private void askStripe(ToAsk part) {
		RefundRequest request = part.request();
		RefundState state = part.stripeRefundId() == null ? gateway.refund(request)
				: gateway.checkRefund(part.stripeRefundId());
		answers.save(request.partId(), request.attempt(), state, null);
	}

	private List<ToAsk> underWay(long refundId) {
		return transaction.execute(status -> parts.findByRefundIdOrderById(refundId)
			.stream()
			.filter(part -> part.getStatus() == RefundPartStatus.PROCESSING)
			.map(this::toAsk)
			.toList());
	}

	private ToAsk toAsk(RefundPart part) {
		return new ToAsk(new RefundRequest(part.getId(), part.getCreatedAt(),
				payments.findById(part.getPaymentId()).orElseThrow().getStripePaymentIntentId(), part.getAmount()),
				part.getStripeRefundId());
	}

	private void follow(Refund refund, List<RefundPart> all) {
		refund.follow(all.stream().map(RefundPart::getStatus).toList(), clock.now());
		refunds.flush();
	}

	private static void checkWaiting(Refund refund) {
		if (refund.getStatus() == RefundStatus.CLOSED) {
			throw ApiException.notPossibleNow("The amount changed, so this refund was replaced. Please go back.");
		}
		if (refund.getStatus() != RefundStatus.WAITING_FOR_CARD) {
			throw ApiException.notPossibleNow("The card for this refund was already chosen.");
		}
	}

	/** While a refund has failed as a whole, its lines are open and other things can happen to them. */
	private void checkStillRight(Refund refund, List<RefundPart> failed) {
		if (refund.getStatus() == RefundStatus.FAILED) {
			boolean sameLines = ledger.openLines(refund.getPolicyId())
				.stream()
				.map(LedgerEntry::id)
				.collect(Collectors.toSet())
				.equals(refund.getLines());
			if (!sameLines || refunds.findOpen(refund.getPolicyId()).isPresent()) {
				throw ApiException
					.notPossibleNow("The amount changed since this refund failed, so it cannot be sent again.");
			}
		}
		Map<Long, BigDecimal> left = cards.paid(refund.getPolicyId())
			.stream()
			.collect(Collectors.toMap(RefundPlan.Paid::paymentId, RefundPlan.Paid::left));
		if (failed.stream().anyMatch(part -> part.getAmount().compareTo(left.get(part.getPaymentId())) > 0)) {
			throw ApiException.notPossibleNow("This card can no longer take the amount back.");
		}
	}

	/** Not found also for another customer's refund. */
	private long policyOf(AppUser user, long refundId) {
		Optional<Long> policyId = refunds.findPolicyId(refundId);
		return policies.visible(user, policyId.orElseThrow(ApiException::notFound)).getId();
	}

}
