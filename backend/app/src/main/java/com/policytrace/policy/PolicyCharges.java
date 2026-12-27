package com.policytrace.policy;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;
import com.policytrace.ledger.EntryType;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.policy.CoverageRepository.WithVersion;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.Proration;

/** What signing and withdrawing do to the coverages and to the ledger. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class PolicyCharges {

	private final CoverageRepository coverages;

	private final Policies policies;

	private final Ledger ledger;

	private final BusinessClock clock;

	PolicyCharges(CoverageRepository coverages, Policies policies, Ledger ledger, BusinessClock clock) {
		this.coverages = coverages;
		this.policies = policies;
		this.ledger = ledger;
		this.clock = clock;
	}

	/** The policy is signed: one PREMIUM entry for each coverage, from its start to the end of the policy. */
	public void confirmAndCharge(Policy policy, long event) {
		LocalDate today = clock.today();
		List<WithVersion> all = coverages.versions(policy.getId());
		all.forEach(each -> each.coverage().confirm());
		policies.flush();
		for (WithVersion each : all) {
			Charge charge = Charge.charge(Proration.of(each.coverage().getAnnualPrice(), policy.term(),
					each.version().getEffectiveDate()));
			ledger.post(policy.getId(), each.version().getId(), event, EntryType.PREMIUM, charge, today);
		}
	}

	/** The policy is withdrawn: every charge that still stands is taken back. */
	void withdrawAndReverse(Policy policy, long event) {
		coverages.findByPolicyIdOrderById(policy.getId()).forEach(Coverage::withdraw);
		policies.flush();
		List<LedgerEntry> entries = ledger.entries(policy.getId());
		Set<Long> reversed = entries.stream().map(LedgerEntry::reversesId).collect(Collectors.toSet());
		for (LedgerEntry entry : entries) {
			if (entry.type() != EntryType.REVERSAL && !reversed.contains(entry.id())) {
				ledger.reverse(policy.getId(), entry.id(), event, clock.today());
			}
		}
	}

}
