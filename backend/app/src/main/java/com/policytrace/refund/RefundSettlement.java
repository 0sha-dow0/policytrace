package com.policytrace.refund;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.cancellation.CancellationCharges;
import com.policytrace.policy.Policies;
import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyStatus;
import com.policytrace.policy.Settlement;

/** Every change to the charges of a policy goes through here, also cancelling it. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class RefundSettlement implements Settlement {

	private final Policies policies;

	private final CancellationCharges cancellation;

	private final RefundRequests requests;

	RefundSettlement(Policies policies, CancellationCharges cancellation, RefundRequests requests) {
		this.policies = policies;
		this.cancellation = cancellation;
		this.requests = requests;
	}

	@Override
	public void beforeChange(long policyId, long eventId) {
		requests.closeWaiting(policyId, eventId);
	}

	/** A cancelled policy has no next bill, so its credit always becomes a refund. */
	@Override
	public void afterChange(long policyId, long eventId) {
		Policy policy = policies.lock(policyId);
		boolean cancelled = policy.getStatus() == PolicyStatus.CANCELLED;
		if (cancelled) {
			cancellation.bringUpToDate(policy, eventId);
		}
		if (cancelled || requests.closedOneFor(eventId)) {
			requests.start(policyId, eventId);
		}
	}

}
