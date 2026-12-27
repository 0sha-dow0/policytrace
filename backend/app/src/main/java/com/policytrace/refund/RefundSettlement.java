package com.policytrace.refund;

import org.springframework.stereotype.Component;

import com.policytrace.policy.Settlement;

/** Not built yet. Does nothing, which is right as long as no policy is cancelled and no refund exists. */
@Component
class RefundSettlement implements Settlement {

	@Override
	public void beforeChange(long policyId, long eventId) {
	}

	@Override
	public void afterChange(long policyId, long eventId) {
	}

}
