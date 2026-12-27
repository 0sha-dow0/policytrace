package com.policytrace.cancellation;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;
import com.policytrace.ledger.EntryType;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.policy.CoverageRepository;
import com.policytrace.policy.CoverageRepository.WithVersion;
import com.policytrace.policy.CoverageStatus;
import com.policytrace.policy.Policy;
import com.policytrace.pricing.Cancellation;
import com.policytrace.pricing.Cancellation.CoverageCredit;
import com.policytrace.pricing.Cancellation.Covered;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.pricing.Charge;

/** The credits and the fee of a cancelled policy. The preview, cancelling and a later correction all use this. */
@Component
public class CancellationCharges {

	private final CoverageRepository coverages;

	private final Ledger ledger;

	private final BusinessClock clock;

	CancellationCharges(CoverageRepository coverages, Ledger ledger, BusinessClock clock) {
		this.coverages = coverages;
		this.ledger = ledger;
		this.clock = clock;
	}

	/** Changes nothing. The date must be from the start to the end of the policy. */
	Cancellation calculate(Policy policy, LocalDate cancelledOn, CancelledBy cancelledBy) {
		return Cancellation.of(policy.term(), cancelledOn, cancelledBy, charged(policy).values()
			.stream()
			.map(each -> new Covered(each.coverage().getId(), each.coverage().getAnnualPrice(),
					each.version().getEffectiveDate()))
			.toList());
	}

	/**
	 * Compares the credits and the fee in the ledger with what they should be. Only those that differ are reversed
	 * and posted again. For a policy that was cancelled just now, that is all of them.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void bringUpToDate(Policy policy, long event) {
		Cancellation right = calculate(policy, policy.getCancelledOn(), policy.getCancelledBy());
		Map<Long, Charge> credits = right.credits()
			.stream()
			.collect(Collectors.toMap(CoverageCredit::coverageId, CoverageCredit::charge));
		List<LedgerEntry> posted = standing(policy.getId());
		Map<Long, Long> coverageOfVersion = coverages.versions(policy.getId())
			.stream()
			.collect(Collectors.toMap(each -> each.version().getId(), each -> each.coverage().getId()));

		for (WithVersion each : charged(policy).values()) {
			long coverage = each.coverage().getId();
			replace(policy, event, EntryType.CANCELLATION_CREDIT, each.version().getId(),
					find(posted, EntryType.CANCELLATION_CREDIT, coverage, coverageOfVersion), credits.get(coverage));
		}
		replace(policy, event, EntryType.EARLY_CANCELLATION_FEE, null,
				find(posted, EntryType.EARLY_CANCELLATION_FEE, null, coverageOfVersion), right.fee().orElse(null));
	}

	private void replace(Policy policy, long event, EntryType type, Long version, LedgerEntry before, Charge after) {
		if (Objects.equals(before == null ? null : before.charge(), after)) {
			return;
		}
		if (before != null) {
			ledger.reverse(policy.getId(), before.id(), event, clock.today());
		}
		if (after != null) {
			ledger.post(policy.getId(), version, event, type, after, clock.today());
		}
	}

	private static LedgerEntry find(List<LedgerEntry> entries, EntryType type, Long coverage,
			Map<Long, Long> coverageOfVersion) {
		return entries.stream()
			.filter(entry -> entry.type() == type
					&& Objects.equals(coverageOfVersion.get(entry.coverageVersionId()), coverage))
			.findFirst()
			.orElse(null);
	}

	/** The entries that were not reversed. */
	private List<LedgerEntry> standing(long policyId) {
		List<LedgerEntry> all = ledger.entries(policyId);
		Set<Long> reversed = all.stream().map(LedgerEntry::reversesId).collect(Collectors.toSet());
		return all.stream().filter(entry -> !reversed.contains(entry.id())).toList();
	}

	/** Every confirmed coverage with its latest version, by its id. Nothing else was charged. */
	Map<Long, WithVersion> charged(Policy policy) {
		Map<Long, WithVersion> latest = new LinkedHashMap<>();
		for (WithVersion each : coverages.versions(policy.getId())) {
			if (each.coverage().getStatus() == CoverageStatus.CONFIRMED) {
				// The versions come in order, so the last one stays.
				latest.put(each.coverage().getId(), each);
			}
		}
		return latest;
	}

}
