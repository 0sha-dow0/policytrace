package com.policytrace.demo;

import static com.policytrace.payment.PaymentGateway.TestCard.MASTERCARD;
import static com.policytrace.payment.PaymentGateway.TestCard.VISA;
import static com.policytrace.pricing.AddOn.HIRED_AUTO;
import static com.policytrace.pricing.AddOn.LIQUOR_LIABILITY;
import static com.policytrace.pricing.BusinessType.BAKERY;
import static com.policytrace.pricing.BusinessType.RESTAURANT;
import static com.policytrace.pricing.BusinessType.SHOP;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.policytrace.payment.PaymentGateway.TestCard;
import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.BasePremium;
import com.policytrace.pricing.BusinessType;
import com.policytrace.pricing.Cancellation;
import com.policytrace.pricing.Cancellation.Covered;
import com.policytrace.pricing.CancelledBy;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.pricing.DateCorrection;
import com.policytrace.pricing.Proration;
import com.policytrace.pricing.Term;
import com.policytrace.pricing.Total;

/**
 * One ready-made customer, and what happened on which day (SPEC 13).
 *
 * @param addOns on the policy from the start
 */
record DemoStory(String name, String email, BusinessType type, BigDecimal annualSales, List<AddOn> addOns,
		LocalDate start, List<Step> steps) {

	static final CoverageLimit LIMIT = CoverageLimit.ONE_MILLION;

	sealed interface Step {

		LocalDate day();

	}

	record Signed(LocalDate day) implements Step {
	}

	/** Everything that is open. */
	record Paid(LocalDate day, TestCard card) implements Step {
	}

	/** Recorded and signed on the day it starts. */
	record Added(LocalDate day, AddOn addOn) implements Step {
	}

	record Corrected(LocalDate day, AddOn addOn, LocalDate startsOn, String reason) implements Step {
	}

	/** By the customer, from this day. */
	record Cancelled(LocalDate day, String reason) implements Step {
	}

	/** To the card of the first payment. */
	record Refunded(LocalDate day) implements Step {
	}

	static List<DemoStory> all(LocalDate today) {
		return List.of(rosewood(today), harbor(today), maple(today), juniper(today), corner(today), sunny(today));
	}

	/** The debrief. With 200 days left, correcting the date to one week earlier makes $35.00 due. */
	private static DemoStory rosewood(LocalDate today) {
		LocalDate start = startOfTermEnding(today.plusDays(179));
		LocalDate added = today.minusDays(21);
		return new DemoStory("Rosewood Bakery", "owner@rosewoodbakery.example", BAKERY, new BigDecimal("500000.00"),
				List.of(), start, List.of(new Signed(start), new Paid(start, VISA), new Added(added, HIRED_AUTO),
						new Paid(added, MASTERCARD)));
	}

	private static DemoStory harbor(LocalDate today) {
		LocalDate start = startOfTermEnding(today.plusDays(30));
		return new DemoStory("Harbor Books", "owner@harborbooks.example", SHOP, new BigDecimal("500000.00"),
				List.of(), start, List.of(new Signed(start), new Paid(start, VISA)));
	}

	/** Nothing happened yet, so it can be signed with the real DocuSign. */
	private static DemoStory maple(LocalDate today) {
		return new DemoStory("Maple Street Diner", "owner@maplestreet.example", RESTAURANT,
				new BigDecimal("500000.00"), List.of(), today, List.of());
	}

	private static DemoStory juniper(LocalDate today) {
		LocalDate start = startOfTermEnding(today.plusDays(120));
		LocalDate added = today.minusDays(80);
		return new DemoStory("Juniper Cafe", "owner@junipercafe.example", RESTAURANT, new BigDecimal("250000.00"),
				List.of(), start, List.of(new Signed(start), new Paid(start, VISA), new Added(added, LIQUOR_LIABILITY),
						new Paid(added, VISA),
						new Corrected(today.minusDays(60), LIQUOR_LIABILITY, today.minusDays(87),
								"The cafe started serving wine a week earlier."),
						new Paid(today.minusDays(59), VISA)));
	}

	private static DemoStory corner(LocalDate today) {
		LocalDate start = startOfTermEnding(today.plusDays(150));
		LocalDate added = today.minusDays(50);
		return new DemoStory("Corner Flowers", "owner@cornerflowers.example", SHOP, new BigDecimal("500000.00"),
				List.of(), start, List.of(new Signed(start), new Paid(start, VISA), new Added(added, HIRED_AUTO),
						new Paid(added, MASTERCARD), new Corrected(today.minusDays(10), HIRED_AUTO, today.minusDays(45),
								"The shop rented its first delivery van five days later than planned.")));
	}

	private static DemoStory sunny(LocalDate today) {
		LocalDate cancelled = today.minusDays(14);
		LocalDate start = startOfTermEnding(cancelled.plusDays(92));
		return new DemoStory("Sunny Side Bakery", "owner@sunnysidebakery.example", BAKERY,
				new BigDecimal("500000.00"), List.of(HIRED_AUTO), start,
				List.of(new Signed(start), new Paid(start, VISA),
						new Cancelled(cancelled, "The owner retired and closed the bakery."),
						new Refunded(cancelled.plusDays(1))));
	}

	/** No term of one year ends on Feb 29. Then it ends one day earlier. */
	private static LocalDate startOfTermEnding(LocalDate end) {
		return end.minusYears(1);
	}

	/**
	 * What Stripe has to move, one amount for each step that pays or refunds. Stripe comes first, so the ledger
	 * cannot be asked yet. When the story is saved, each amount is checked against it.
	 */
	List<BigDecimal> amounts() {
		Term term = Term.oneYearFrom(start);
		BigDecimal mainPrice = BasePremium.of(annualSales, type, LIMIT).yearlyPrice();
		Map<AddOn, Charge> charges = new EnumMap<>(AddOn.class);
		List<BigDecimal> open = new ArrayList<>();
		List<BigDecimal> moved = new ArrayList<>();
		for (Step step : steps) {
			switch (step) {
				case Signed signed -> {
					open.add(charge(mainPrice, term, start).amount());
					addOns.forEach(addOn -> charges.put(addOn, charge(addOn.yearlyPrice(), term, start)));
					charges.values().forEach(charge -> open.add(charge.amount()));
				}
				case Added added -> {
					Charge charge = charge(added.addOn().yearlyPrice(), term, added.day());
					charges.put(added.addOn(), charge);
					open.add(charge.amount());
				}
				case Corrected corrected -> {
					DateCorrection correction = DateCorrection.of(charges.get(corrected.addOn()),
							corrected.addOn().yearlyPrice(), term, corrected.startsOn());
					charges.put(corrected.addOn(), correction.rebill());
					open.add(correction.difference());
				}
				case Cancelled cancelled -> {
					List<Covered> covered = new ArrayList<>(List.of(new Covered(-1, mainPrice, start)));
					charges.forEach((addOn, charge) -> covered.add(new Covered(addOn.ordinal(), addOn.yearlyPrice(),
							((Proration) charge.calculation()).from())));
					open.add(Cancellation.of(term, cancelled.day(), CancelledBy.CUSTOMER, covered).total());
				}
				case Paid paid -> moved.add(settle(open));
				case Refunded refunded -> moved.add(settle(open));
			}
		}
		return moved;
	}

	private static Charge charge(BigDecimal yearlyPrice, Term term, LocalDate from) {
		return Charge.charge(Proration.of(yearlyPrice, term, from));
	}

	private static BigDecimal settle(List<BigDecimal> open) {
		BigDecimal amount = Total.of(open).abs();
		open.clear();
		return amount;
	}

}
