package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import com.policytrace.customer.Customer;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.pricing.AccountSummary.LineState;
import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.BasePremium;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.pricing.Proration;
import com.policytrace.pricing.Term;

/** The price of a new policy, with everything behind it. All money comes from the pricing module. */
record Quote(Customer customer, Term term, CoverageLimit limit, BasePremium base, List<PricedCoverage> coverages) {

	static final String MAIN_COVER = "GENERAL_LIABILITY";

	/** @param charge what is charged for it once the policy is signed */
	record PricedCoverage(String code, String name, BigDecimal annualPrice, Charge charge) {
	}

	/** @throws IllegalArgumentException when the sales are too low to price */
	static Quote of(Customer customer, CoverageLimit limit, LocalDate startDate, List<AddOn> addOns) {
		Term term = Term.oneYearFrom(startDate);
		BasePremium base = BasePremium.of(customer.getAnnualSales(), customer.getBusinessType(), limit);
		List<PricedCoverage> coverages = new ArrayList<>();
		coverages.add(priced(MAIN_COVER, "General liability", base.yearlyPrice(), term));
		for (AddOn addOn : addOns) {
			coverages.add(priced(addOn.name(), addOn.title(), addOn.yearlyPrice(), term));
		}
		return new Quote(customer, term, limit, base, coverages);
	}

	private static PricedCoverage priced(String code, String name, BigDecimal annualPrice, Term term) {
		return new PricedCoverage(code, name, annualPrice,
				Charge.charge(Proration.of(annualPrice, term, term.start())));
	}

	BigDecimal total() {
		return AccountSummary.of(
				coverages.stream()
					.map(coverage -> new AccountSummary.Line(coverage.charge().amount(), LineState.OPEN))
					.toList(),
				BigDecimal.ZERO, BigDecimal.ZERO)
			.amountDue();
	}

}
