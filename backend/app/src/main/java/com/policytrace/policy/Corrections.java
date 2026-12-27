package com.policytrace.policy;

import java.util.Optional;
import java.util.function.Function;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.ledger.Ledger;
import com.policytrace.payment.PaymentService;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/**
 * Previews and saves corrections. What a correction changes is worked out by {@link DateCorrections} and
 * {@link PriceCorrections}. The steps are the same for both.
 */
@Service
public class Corrections {

	/** What the first look at the policy found. */
	private record FirstLook(PolicyPage firstAnswer, PolicyStatus status, boolean changesCharge) {
	}

	private final Policies policies;

	private final CoverageVersionRepository versions;

	private final PolicyEvents events;

	private final PolicyDocuments documents;

	private final Settlement settlement;

	private final Ledger ledger;

	private final PolicyViews views;

	private final PaymentService payments;

	private final IdempotencyKeys keys;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	Corrections(Policies policies, CoverageVersionRepository versions, PolicyEvents events, PolicyDocuments documents,
			Settlement settlement, Ledger ledger, PolicyViews views, PaymentService payments, IdempotencyKeys keys,
			TransactionTemplate transaction, BusinessClock clock) {
		this.policies = policies;
		this.versions = versions;
		this.events = events;
		this.documents = documents;
		this.settlement = settlement;
		this.ledger = ledger;
		this.views = views;
		this.payments = payments;
		this.keys = keys;
		this.transaction = transaction;
		this.clock = clock;
	}

	/** Makes the real correction, looks at the account, and takes everything back. So the two can never differ. */
	CorrectionPreview preview(AppUser broker, long policyId, Function<Policy, Correction> workOut) {
		return transaction.execute(status -> {
			status.setRollbackOnly();
			Policy policy = policies.lock(broker, policyId);
			checkSigned(policy);
			Correction correction = workOut.apply(policy);
			AccountSummary before = ledger.summary(policyId);
			int entriesBefore = ledger.entries(policyId).size();
			save(broker, policy, correction, "Preview");
			return CorrectionPreview.of(correction, before, ledger.summary(policyId), ledger.entries(policyId),
					entriesBefore);
		});
	}

	public PolicyPage correct(AppUser broker, long policyId, long version, String reason, RequestKey key,
			Function<Policy, Correction> workOut) {
		// 1. Everything that can be refused is refused before Stripe is asked to close anything.
		FirstLook first = transaction.execute(status -> {
			Policy policy = policies.lock(broker, policyId);
			Optional<PolicyPage> answer = keys.find(key, PolicyPage.class);
			if (answer.isPresent()) {
				return new FirstLook(answer.get(), null, false);
			}
			policy.checkVersion(version);
			checkSigned(policy);
			return new FirstLook(null, policy.getStatus(), workOut.apply(policy).changesCharge());
		});
		if (first.firstAnswer() != null) {
			return first.firstAnswer();
		}

		// 2. No transaction is open here, because this asks Stripe. A customer who was faster has paid the old
		// amount. That is saved by now, and the correction goes on from there.
		if (first.changesCharge()) {
			payments.closeOpenPage(policyId, "Your amount changed. Please pay again.");
		}

		// 3. The correction itself, all or nothing.
		return keys.once(key, HttpStatus.OK, PolicyPage.class, () -> {
			Policy policy = policies.lock(broker, policyId);
			// The first payment makes the policy active, which is one new version. Any other one is someone else's.
			boolean paidMeanwhile = first.status() == PolicyStatus.AWAITING_PAYMENT
					&& policy.getStatus() == PolicyStatus.ACTIVE;
			policy.checkVersion(paidMeanwhile ? version + 1 : version);
			Correction correction = workOut.apply(policy);
			if (correction.changesCharge()) {
				payments.checkNoOpenPage(policyId);
			}
			save(broker, policy, correction, reason);
			return views.page(policy);
		});
	}

	/** The order is fixed in the contract. */
	private void save(AppUser broker, Policy policy, Correction correction, String reason) {
		long version = policy.getVersion();
		long event = events.byPerson(policy.getId(), correction.type(), broker.id(), reason, correction.details());
		if (correction.changesCharge()) {
			settlement.beforeChange(policy.getId(), event);
		}
		correction.saveInputs().run();
		if (correction.changesCharge()) {
			CoverageVersion next = versions.save(correction.current().version().replacedBy(correction.effectiveDate(),
					clock.today(), clock.now(), broker.id(), reason));
			policies.flush();
			correction.post().to(next.getId(), event, clock.today());
		}
		documents.correction(policy, correction, reason, event);
		policies.flush();
		if (correction.changesCharge()) {
			settlement.afterChange(policy.getId(), event);
		}
		policies.newVersion(policy, version);
	}

	/** Also expired and cancelled ones, because a mistake can be found late. */
	private static void checkSigned(Policy policy) {
		if (policy.getStatus() == PolicyStatus.AWAITING_SIGNATURE) {
			throw ApiException.notPossibleNow("This policy is not signed yet. Withdraw it and issue it again.");
		}
		if (policy.getStatus() == PolicyStatus.WITHDRAWN) {
			throw ApiException.notPossibleNow("This policy was withdrawn.");
		}
	}

}
