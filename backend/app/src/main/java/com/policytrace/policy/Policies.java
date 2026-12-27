package com.policytrace.policy;

import org.springframework.stereotype.Component;

import com.policytrace.auth.AppUser;
import com.policytrace.web.ApiException;

/**
 * The way to get a policy, for every part of the app. A policyholder gets only their own. For anyone else's,
 * the answer is the same as for a policy that does not exist.
 */
@Component
public class Policies {

	private final PolicyRepository policies;

	Policies(PolicyRepository policies) {
		this.policies = policies;
	}

	public Policy visible(AppUser user, long id) {
		return checkAccess(user, policies.findWithCustomer(id).orElseThrow(ApiException::notFound));
	}

	/** For a change by a person. See {@link #lock(long)}. */
	public Policy lock(AppUser user, long id) {
		return checkAccess(user, lock(id));
	}

	/**
	 * Every change to a policy, its signature or its payments starts here, so changes to one policy wait for each
	 * other. It must be the first thing a transaction reads of the policy, or it could work with old values.
	 */
	public Policy lock(long id) {
		return policies.lockById(id).orElseThrow(ApiException::notFound);
	}

	/** The ledger and the policy events use plain SQL, which does not see changes that JPA has not written yet. */
	public void flush() {
		policies.flush();
	}

	private static Policy checkAccess(AppUser user, Policy policy) {
		if (!user.isBroker() && !policy.getCustomer().getId().equals(user.customerId())) {
			throw ApiException.notFound();
		}
		return policy;
	}

}
