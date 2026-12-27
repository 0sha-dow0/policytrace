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

	private final Settlement settlement;

	private final BusinessClock clock;

	PolicyCharges(CoverageRepository coverages, Policies policies, Ledger ledger, Settlement settlement,
			BusinessClock clock) {
		this.coverages = coverages;
		this.policies = policies;
		this.ledger = ledger;
		this.settlement = settlement;
		this.clock = clock;
	}

	/** The policy is signed: one PREMIUM entry for each coverage, from its start to the end of the policy. */
	public void confirmAndCharge(Policy policy, long event) {
		LocalDate today = clock.today();
		List<WithVersion> all = coverages.versions(policy.getId());
		all.forEach(each -> each.coverage().confirm());
		policies.flush();
		for (WithVersion each : all) {
			ledger.post(policy.getId(), each.version().getId(), event, EntryType.PREMIUM, fullCharge(policy, each),
					today);
		}
	}

	/** A coverage that was added later is signed. Only that one is confirmed, with one ENDORSEMENT entry. */
	public LedgerEntry confirmAndChargeAdded(Policy policy, long coverageId, long event) {
		long version = policy.getVersion();
		WithVersion added = coverages.current(policy.getId())
			.stream()
			.filter(each -> each.coverage().getId() == coverageId)
			.findFirst()
			.orElseThrow();
		settlement.beforeChange(policy.getId(), event);
		added.coverage().confirm();
		policies.flush();
		LedgerEntry entry = ledger.post(policy.getId(), added.version().getId(), event, EntryType.ENDORSEMENT,
				fullCharge(policy, added), clock.today());
		settlement.afterChange(policy.getId(), event);
		policies.newVersion(policy, version);
		return entry;
	}

	/** The yearly price for the days from the start of the coverage to the end of the policy. */
	static Charge fullCharge(Policy policy, WithVersion each) {
		return Charge.charge(Proration.of(each.coverage().getAnnualPrice(), policy.term(),
				each.version().getEffectiveDate()));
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
