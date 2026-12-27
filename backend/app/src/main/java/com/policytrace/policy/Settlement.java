package com.policytrace.policy;

/**
 * Keeps refunds and the numbers of a cancelled policy right when its charges change. Every change to the charges
 * of a signed policy calls both methods, in its own transaction and with the policy already locked.
 */
public interface Settlement {

	/**
	 * Before the change. Closes a refund that still waits for a card, because its amount is about to change.
	 *
	 * @throws com.policytrace.web.ApiException NOT_POSSIBLE_NOW while money is being sent back
	 */
	void beforeChange(long policyId, long eventId);

	/**
	 * After the change. For a cancelled policy, calculates the credits and the fee again and replaces those that
	 * differ. Then asks for a new refund, if a refund was closed before or the policy is cancelled, and the
	 * customer has a credit.
	 */
	void afterChange(long policyId, long eventId);

}
