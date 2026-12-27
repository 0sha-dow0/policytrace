package com.policytrace.policy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.auth.AppUser;
import com.policytrace.payment.PaymentService;
import com.policytrace.signing.SigningService;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/** Takes back a policy before it is active. */
@Service
class PolicyWithdrawal {

	private final Policies policies;

	private final PolicyCharges charges;

	private final PolicyEvents events;

	private final PolicyViews views;

	private final PaymentService payments;

	private final SigningService signing;

	private final IdempotencyKeys keys;

	private final TransactionTemplate transaction;

	PolicyWithdrawal(Policies policies, PolicyCharges charges, PolicyEvents events, PolicyViews views,
			PaymentService payments, SigningService signing, IdempotencyKeys keys, TransactionTemplate transaction) {
		this.policies = policies;
		this.charges = charges;
		this.events = events;
		this.views = views;
		this.payments = payments;
		this.signing = signing;
		this.keys = keys;
		this.transaction = transaction;
	}

	PolicyPage withdraw(AppUser broker, long policyId, long version, String reason, RequestKey key) {
		// 1. Everything that can be refused is refused before Stripe is asked to close anything. The key is read
		// under the lock: a repeated request then sees either the old policy or the finished answer.
		Optional<PolicyPage> firstAnswer = transaction.execute(status -> {
			Policy policy = policies.lock(broker, policyId);
			Optional<PolicyPage> answer = keys.find(key, PolicyPage.class);
			if (answer.isEmpty()) {
				check(policy, version);
			}
			return answer;
		});
		if (firstAnswer.isPresent()) {
			return firstAnswer.get();
		}

		// 2. No transaction is open here, because this asks Stripe.
		if (!payments.closeOpenPage(policyId, "This payment page was closed because the policy was being withdrawn.")) {
			throw new ApiException(HttpStatus.CONFLICT, "POLICY_ALREADY_PAID",
					"The customer has just paid. The policy is active and can no longer be withdrawn.");
		}

		// 3. The withdrawal itself, all or nothing.
		List<String> envelopes = new ArrayList<>();
		PolicyPage page = keys.once(key, HttpStatus.OK, PolicyPage.class, () -> {
			Policy policy = policies.lock(broker, policyId);
			check(policy, version);
			payments.checkNoOpenPage(policyId);
			long event = events.byPerson(policyId, EventType.WITHDRAWN, broker.id(), reason, Map.of());
			policy.withdraw();
			envelopes.addAll(signing.closeSignatures(policyId));
			charges.withdrawAndReverse(policy, event);
			return views.page(policy);
		});

		// 4. Only tidying up. The withdrawal counts even if DocuSign does not answer.
		envelopes.forEach(envelope -> signing.cancelEnvelope(envelope, reason));
		return page;
	}

	private static void check(Policy policy, long version) {
		policy.checkVersion(version);
		if (policy.getStatus() == PolicyStatus.WITHDRAWN) {
			throw ApiException.notPossibleNow("This policy is already withdrawn.");
		}
		if (policy.getStatus() != PolicyStatus.AWAITING_SIGNATURE
				&& policy.getStatus() != PolicyStatus.AWAITING_PAYMENT) {
			throw ApiException.notPossibleNow("Only a policy that is not active yet can be withdrawn.");
		}
	}

}
