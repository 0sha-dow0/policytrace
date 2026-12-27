package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.policy.CoverageRepository.WithVersion;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.pricing.AddOn;
import com.policytrace.signing.SigningService;
import com.policytrace.web.ApiException;
import com.policytrace.web.IdempotencyKeys;
import com.policytrace.web.RequestKey;

/** Adds a coverage to an active policy. Nothing is charged before the customer has signed it. */
@Service
public class AddedCoverages {

	/** What the customer will pay for it once it is signed. The names are the contract with the frontend. */
	record Preview(String code, String name, BigDecimal annualPrice, LocalDate effectiveDate, BigDecimal charge,
			String formula, BigDecimal amountDueAfter, BigDecimal creditAfter) {
	}

	private record Added(WithVersion coverage, long event) {
	}

	private final Policies policies;

	private final CoverageRepository coverages;

	private final CoverageVersionRepository versions;

	private final PolicyCharges charges;

	private final PolicyEvents events;

	private final PolicyDocuments documents;

	private final SigningService signing;

	private final Ledger ledger;

	private final PolicyViews views;

	private final IdempotencyKeys keys;

	private final TransactionTemplate transaction;

	private final BusinessClock clock;

	AddedCoverages(Policies policies, CoverageRepository coverages, CoverageVersionRepository versions,
			PolicyCharges charges, PolicyEvents events, PolicyDocuments documents, SigningService signing,
			Ledger ledger, PolicyViews views, IdempotencyKeys keys, TransactionTemplate transaction,
			BusinessClock clock) {
		this.policies = policies;
		this.coverages = coverages;
		this.versions = versions;
		this.charges = charges;
		this.events = events;
		this.documents = documents;
		this.signing = signing;
		this.ledger = ledger;
		this.views = views;
		this.keys = keys;
		this.transaction = transaction;
		this.clock = clock;
	}

	/** Adds and signs it for real, looks at the account, and takes everything back. */
	Preview preview(AppUser broker, long policyId, AddOn addOn, LocalDate effectiveDate) {
		return transaction.execute(status -> {
			status.setRollbackOnly();
			Policy policy = policies.lock(broker, policyId);
			Added added = save(broker, policy, addOn, effectiveDate);
			LedgerEntry entry = charges.confirmAndChargeAdded(policy, added.coverage().coverage().getId(),
					added.event());
			AccountSummary after = ledger.summary(policyId);
			return new Preview(addOn.name(), addOn.title(), addOn.yearlyPrice(), effectiveDate, entry.amount(),
					entry.calculation().formula(), after.unpaid(), after.owedBack());
		});
	}

	public PolicyPage add(AppUser broker, long policyId, long version, AddOn addOn, LocalDate effectiveDate, RequestKey key) {
		return keys.once(key, HttpStatus.CREATED, PolicyPage.class, () -> {
			Policy policy = policies.lock(broker, policyId);
			policy.checkVersion(version);
			save(broker, policy, addOn, effectiveDate);
			policies.newVersion(policy, version);
			return views.page(policy);
		});
	}

	private Added save(AppUser broker, Policy policy, AddOn addOn, LocalDate effectiveDate) {
		check(policy, addOn, effectiveDate);
		long event = events.byPerson(policy.getId(), EventType.COVERAGE_ADDED, broker.id(), null,
				Map.of("code", addOn.name(), "effectiveDate", effectiveDate));
		Coverage coverage = coverages
			.save(new Coverage(policy.getId(), addOn.name(), addOn.title(), addOn.yearlyPrice()));
		CoverageVersion first = versions.save(new CoverageVersion(coverage.getId(), effectiveDate, clock.today(),
				clock.now(), broker.id()));
		WithVersion added = new WithVersion(coverage, first);
		documents.endorsement(policy, added, event);
		return new Added(added, event);
	}

	private void check(Policy policy, AddOn addOn, LocalDate effectiveDate) {
		if (policy.statusOn(clock.today()) != PolicyStatus.ACTIVE) {
			throw ApiException.notPossibleNow("Coverage can only be added to an active policy.");
		}
		if (coverages.findByPolicyIdOrderById(policy.getId())
			.stream()
			.anyMatch(each -> each.getCode().equals(addOn.name()) && each.getStatus() != CoverageStatus.WITHDRAWN)) {
			throw ApiException.invalid("code", "This coverage is already on the policy.");
		}
		policy.checkInTerm(effectiveDate);
	}

	/** Takes back a coverage that the customer has not signed yet. Nothing was charged, so no money changes. */
	PolicyPage withdraw(AppUser broker, long coverageId, long version, String reason, RequestKey key) {
		long policyId = coverages.findPolicyId(coverageId).orElseThrow(ApiException::notFound);
		List<String> envelopes = new ArrayList<>();
		PolicyPage page = keys.once(key, HttpStatus.OK, PolicyPage.class, () -> {
			Policy policy = policies.lock(broker, policyId);
			policy.checkVersion(version);
			if (policy.getStatus() == PolicyStatus.AWAITING_SIGNATURE) {
				throw ApiException.notPossibleNow("The policy itself is not signed yet. Withdraw the whole policy.");
			}
			Coverage coverage = coverages.findById(coverageId).orElseThrow();
			if (coverage.getStatus() != CoverageStatus.AWAITING_SIGNATURE) {
				throw ApiException.notPossibleNow(coverage.getStatus() == CoverageStatus.WITHDRAWN
						? "This coverage is already withdrawn." : "This coverage is already signed.");
			}
			events.byPerson(policyId, EventType.COVERAGE_WITHDRAWN, broker.id(), reason,
					Map.of("coverage", coverageId));
			coverage.withdraw();
			envelopes.addAll(signing.closeSignaturesOfCoverage(coverageId));
			policies.newVersion(policy, version);
			return views.page(policy);
		});
		// Only tidying up. The withdrawal counts even if DocuSign does not answer.
		envelopes.forEach(envelope -> signing.cancelEnvelope(envelope, reason));
		return page;
	}

}
