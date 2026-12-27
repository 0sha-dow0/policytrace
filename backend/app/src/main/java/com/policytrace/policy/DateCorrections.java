package com.policytrace.policy;

import java.time.LocalDate;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.policytrace.BusinessClock;
import com.policytrace.ledger.Ledger;
import com.policytrace.policy.CoverageRepository.WithVersion;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.DateCorrection;
import com.policytrace.web.ApiException;

/** Works out what happens when an added coverage started on another day (SPEC 4.4). */
@Component
public class DateCorrections {

	private final CoverageRepository coverages;

	private final Ledger ledger;

	private final BusinessClock clock;

	DateCorrections(CoverageRepository coverages, Ledger ledger, BusinessClock clock) {
		this.coverages = coverages;
		this.ledger = ledger;
		this.clock = clock;
	}

	public Correction workOut(Policy policy, long coverageId, LocalDate newDate) {
		WithVersion current = coverages.current(policy.getId())
			.stream()
			.filter(each -> each.coverage().getId() == coverageId)
			.findFirst()
			.orElseThrow(ApiException::notFound);
		LocalDate oldDate = current.version().getEffectiveDate();
		check(policy, current.coverage(), oldDate, newDate);

		// Always the latest charge, never the first one.
		Charge latest = ledger.latestCharge(coverageId).orElseThrow().charge();
		DateCorrection correction = DateCorrection.of(latest, current.coverage().getAnnualPrice(), policy.term(),
				newDate);
		String sentence = Wording.dateCorrected(current.coverage().getName(), correction, clock.today());
		return new Correction(EventType.DATE_CORRECTED, current, newDate, latest, correction.rebill(),
				correction.difference(), sentence,
				Map.of("coverage", coverageId, "effectiveDate", Correction.change(oldDate, newDate), "sentence",
						sentence),
				null, () -> {
				}, (version, event, today) -> ledger.correctDate(policy.getId(), version, event, correction, today));
	}

	private static void check(Policy policy, Coverage coverage, LocalDate oldDate, LocalDate newDate) {
		if (coverage.isMainCover()) {
			throw ApiException.notPossibleNow("The general liability coverage always starts with the policy.");
		}
		if (coverage.getStatus() == CoverageStatus.WITHDRAWN) {
			throw ApiException.notPossibleNow("This coverage was withdrawn.");
		}
		if (coverage.getStatus() == CoverageStatus.AWAITING_SIGNATURE) {
			throw ApiException
				.notPossibleNow("This coverage is not signed yet. Withdraw it and add it with the right date.");
		}
		policy.checkInTerm(newDate);
		if (policy.getCancelledOn() != null && !newDate.isBefore(policy.getCancelledOn())) {
			throw ApiException.invalid("effectiveDate",
					"Choose a date before the cancellation on " + Wording.date(policy.getCancelledOn()) + ".");
		}
		if (newDate.equals(oldDate)) {
			throw ApiException.invalid("effectiveDate", "The coverage already starts on this day.");
		}
	}

}
