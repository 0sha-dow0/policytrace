package com.policytrace.cancellation;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.ledger.Ledger;
import com.policytrace.payment.PaymentService;
import com.policytrace.policy.Coverage;
import com.policytrace.policy.CoverageRepository;
import com.policytrace.policy.CoverageStatus;
import com.policytrace.policy.EventType;
import com.policytrace.policy.Policies;
import com.policytrace.policy.Policy;
import com.policytrace.policy.PolicyEvents;
import com.policytrace.policy.PolicyPage;
import com.policytrace.policy.PolicyStatus;
import com.policytrace.policy.PolicyViews;
import com.policytrace.policy.Settlement;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.refund.RefundRequests;
import com.policytrace.signing.Document;
import com.policytrace.signing.DocumentRepository;
import com.policytrace.signing.DocumentType;
import com.policytrace.signing.SigningService;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/** Ends an active policy before its end date (SPEC 4.6). */
@Service
class PolicyCancellation {

	private final Policies policies;

	private final CoverageRepository coverages;

	private final CancellationCharges charges;

	private final Ledger ledger;

	private final Settlement settlement;

	private final RefundRequests refunds;

	private final PaymentService payments;

	private final SigningService signing;

	private final DocumentRepository documents;

	private final PolicyEvents events;

	private final PolicyViews views;

	private final IdempotencyKeys keys;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	PolicyCancellation(Policies policies, CoverageRepository coverages, CancellationCharges charges, Ledger ledger,
			Settlement settlement, RefundRequests refunds, PaymentService payments, SigningService signing,
			DocumentRepository documents, PolicyEvents events, PolicyViews views, IdempotencyKeys keys,
			TransactionTemplate transaction, BusinessClock clock) {
		this.policies = policies;
		this.coverages = coverages;
		this.charges = charges;
		this.ledger = ledger;
		this.settlement = settlement;
		this.refunds = refunds;
		this.payments = payments;
		this.signing = signing;
		this.documents = documents;
		this.events = events;
		this.views = views;
		this.keys = keys;
		this.transaction = transaction;
		this.clock = clock;
	}

	CancellationPreview preview(AppUser broker, long policyId, LocalDate cancelledOn, CancelledBy cancelledBy) {
		return transaction.execute(status -> {
			Policy policy = policies.visible(broker, policyId);
			check(policy, cancelledOn);
			return calculate(policy, cancelledOn, cancelledBy);
		});
	}

	PolicyPage cancel(AppUser broker, long policyId, CancellationRequest request, RequestKey key) {
		// 1. Everything that can be refused is refused before Stripe is asked to close anything.
		Optional<PolicyPage> firstAnswer = transaction.execute(status -> {
			Policy policy = policies.lock(broker, policyId);
			Optional<PolicyPage> answer = keys.find(key, PolicyPage.class);
			if (answer.isEmpty()) {
				check(policy, request);
			}
			return answer;
		});
		if (firstAnswer.isPresent()) {
			return firstAnswer.get();
		}

		// 2. No transaction is open here, because this asks Stripe. If the customer was faster, their payment is
		// recorded now and counts below.
		payments.closeOpenPage(policyId, "This payment page was closed because the policy was being cancelled.");

		// 3. The cancellation itself, all or nothing.
		List<String> envelopes = new ArrayList<>();
		PolicyPage page = keys.once(key, HttpStatus.OK, PolicyPage.class, () -> {
			Policy policy = policies.lock(broker, policyId);
			check(policy, request);
			payments.checkNoOpenPage(policyId);
			CancellationPreview money = calculate(policy, request.cancelledOn(), request.cancelledBy());
			long event = events.byPerson(policyId, EventType.CANCELLED, broker.id(), request.reason(),
					Map.of("cancelledOn", request.cancelledOn().toString(), "cancelledBy", request.cancelledBy()));
			settlement.beforeChange(policyId, event);
			policy.cancel(request.cancelledOn(), request.cancelledBy());
			withdrawUnsigned(policyId);
			envelopes.addAll(signing.closeSignatures(policyId));
			documents.save(new Document(policyId, event, DocumentType.CANCELLATION, CancellationDocument.title(policy),
					CancellationDocument.html(policy, money, request.reason())));
			policies.flush();
			settlement.afterChange(policyId, event);
			return views.page(policy);
		});

		// 4. Only tidying up. The cancellation counts even if DocuSign does not answer.
		envelopes.forEach(envelope -> signing.cancelEnvelope(envelope, request.reason()));
		return page;
	}

	/** What is reserved by an open payment page or a waiting refund is open again once the policy is cancelled. */
	private CancellationPreview calculate(Policy policy, LocalDate cancelledOn, CancelledBy cancelledBy) {
		Map<Long, String> names = charges.charged(policy)
			.values()
			.stream()
			.collect(Collectors.toMap(each -> each.coverage().getId(), each -> each.coverage().getName()));
		return CancellationPreview.of(cancelledOn, cancelledBy, charges.calculate(policy, cancelledOn, cancelledBy),
				ledger.summary(policy.getId()).balance(), names);
	}

	private void withdrawUnsigned(long policyId) {
		coverages.findByPolicyIdOrderById(policyId)
			.stream()
			.filter(coverage -> coverage.getStatus() == CoverageStatus.AWAITING_SIGNATURE)
			.forEach(Coverage::withdraw);
	}

	private void check(Policy policy, CancellationRequest request) {
		policy.checkVersion(request.version());
		check(policy, request.cancelledOn());
	}

	private void check(Policy policy, LocalDate cancelledOn) {
		PolicyStatus status = policy.statusOn(clock.today());
		if (status != PolicyStatus.ACTIVE) {
			throw ApiException.notPossibleNow(status == PolicyStatus.CANCELLED ? "This policy is already cancelled."
					: status == PolicyStatus.EXPIRED ? "This policy has ended and can no longer be cancelled."
							: "Only an active policy can be cancelled. Withdraw this one instead.");
		}
		if (cancelledOn.isBefore(policy.getStartDate()) || cancelledOn.isAfter(policy.getEndDate())) {
			throw ApiException.invalid("cancelledOn", "Choose a date from the start to the end of the policy.");
		}
		refunds.checkNoneIsBeingSent(policy.getId());
	}

}
