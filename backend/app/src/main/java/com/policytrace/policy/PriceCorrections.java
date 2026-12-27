package com.policytrace.policy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.policytrace.customer.Customer;
import com.policytrace.ledger.Ledger;
import com.policytrace.policy.CoverageRepository.WithVersion;
import com.policytrace.pricing.BasePremium;
import com.policytrace.pricing.BusinessType;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.pricing.PriceCorrection;
import com.policytrace.pricing.Total;
import com.policytrace.web.ApiException;

/** Works out what happens when the yearly sales, the business type or the limit were wrong (SPEC 4.4, rule 5). */
@Component
class PriceCorrections {

	/** The right values. Null for a value that was right already. */
	record Inputs(BigDecimal annualSales, BusinessType businessType, CoverageLimit limit) {
	}

	private final CoverageRepository coverages;

	private final Ledger ledger;

	PriceCorrections(CoverageRepository coverages, Ledger ledger) {
		this.coverages = coverages;
		this.ledger = ledger;
	}

	Correction workOut(Policy policy, Inputs right) {
		BasePremium before = policy.basePremium();
		BigDecimal sales = right.annualSales() == null ? before.annualSales() : right.annualSales();
		BusinessType type = right.businessType() == null ? policy.getBusinessType() : right.businessType();
		CoverageLimit limit = right.limit() == null ? policy.limit() : right.limit();
		boolean salesChange = sales.compareTo(before.annualSales()) != 0;
		boolean typeChanges = type != policy.getBusinessType();
		boolean limitChanges = limit != policy.limit();
		if (!salesChange && !typeChanges && !limitChanges) {
			throw ApiException.invalid("annualSales", "Change the yearly sales, the business type or the limit.");
		}
		// The rate and the factor saved on the policy stay, unless exactly that input was wrong.
		BasePremium after = price(sales, typeChanges ? type.ratePerThousand() : before.ratePerThousand(),
				limitChanges ? limit.factor() : before.limitFactor());

		Map<String, Object> details = new LinkedHashMap<>();
		List<String> sentences = new ArrayList<>();
		if (salesChange) {
			details.put("annualSales", Correction.change(before.annualSales(), after.annualSales()));
			sentences.add("Your yearly sales are " + Wording.money(after.annualSales()) + ", not "
					+ Wording.money(before.annualSales()) + ".");
		}
		if (typeChanges) {
			details.put("businessType", Correction.change(policy.getBusinessType(), type));
			sentences.add("Your business type is " + word(type) + ", not " + word(policy.getBusinessType()) + ".");
		}
		if (limitChanges) {
			details.put("limit", Correction.change(policy.limit(), limit));
			sentences.add("Your coverage limit is " + Wording.money(limit.amount()) + ", not "
					+ Wording.money(policy.getLimitAmount()) + ".");
		}
		details.put("yearlyPrice", Correction.change(before.yearlyPrice(), after.yearlyPrice()));

		WithVersion main = coverages.current(policy.getId()).getFirst();
		Charge latest = ledger.latestCharge(main.coverage().getId()).orElseThrow().charge();
		boolean samePrice = after.yearlyPrice().equals(before.yearlyPrice());
		PriceCorrection correction = samePrice ? null : PriceCorrection.of(latest, after.yearlyPrice(), policy.term());
		Charge charge = samePrice ? latest : correction.rebill();
		BigDecimal difference = samePrice ? Total.of(List.of()) : correction.difference();

		String sentence = Wording.priceCorrected(sentences, before.yearlyPrice(), after.yearlyPrice(), difference);
		details.put("sentence", sentence);
		return new Correction(EventType.PRICE_CORRECTED, main, main.version().getEffectiveDate(), latest, charge,
				difference, sentence, details, after.formula(), () -> {
					policy.correctPrice(after, type, limit);
					main.coverage().setAnnualPrice(after.yearlyPrice());
					// The next policy starts right. A value that was right here says nothing about the customer.
					Customer customer = policy.getCustomer();
					customer.correctPriceInputs(salesChange ? after.annualSales() : customer.getAnnualSales(),
							typeChanges ? type : customer.getBusinessType());
				}, (version, event, today) -> ledger.correctPrice(policy.getId(), version, event, correction, today));
	}

	private static BasePremium price(BigDecimal sales, BigDecimal rate, BigDecimal factor) {
		try {
			return BasePremium.of(sales, rate, factor);
		}
		catch (IllegalArgumentException e) {
			throw ApiException.invalid("annualSales", e.getMessage());
		}
	}

	private static String word(BusinessType type) {
		return type.name().toLowerCase(Locale.ROOT);
	}

}
