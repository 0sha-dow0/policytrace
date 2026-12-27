package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.ledger.EntryType;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.policy.PolicyHistory.Detail;
import com.policytrace.policy.PolicyHistory.Event;
import com.policytrace.policy.Statements.Kind;
import com.policytrace.policy.Statements.SettledBy;
import com.policytrace.pricing.BasePremium;
import com.policytrace.pricing.Percentage;
import com.policytrace.pricing.Proration;
import com.policytrace.web.ApiException;

/** Everything behind one amount, so nobody has to believe it. Only reads. */
@Component
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class Explanations {

	/**
	 * The names are the contract with the frontend.
	 *
	 * @param words one sentence for the customer
	 * @param unrounded text, because money always has 2 decimals
	 * @param priceFormula how the yearly price was calculated at that time. Only for the main cover, because the price
	 *     of an added coverage is fixed
	 * @param changes what a correction changed. Empty for everything else
	 * @param effectiveDate the first day the amount is for. The fee has none
	 * @param settledBy null as long as nothing has settled it
	 */
	record Explanation(long id, EntryType type, String title, BigDecimal amount, String words, String formula,
			String unrounded, String priceFormula, List<Detail> changes, LocalDate effectiveDate, LocalDate recordedOn,
			Instant recordedAt, String who, String why, Other reverses, Other reversedBy, Settled settledBy) {
	}

	record Other(long id, String title, BigDecimal amount, LocalDate recordedOn) {
	}

	/** @param label the card, like: Visa ending in 4242 */
	record Settled(Kind kind, long id, String label, LocalDate date, BigDecimal amount, String stripeId,
			boolean demo) {
	}

	private final Policies policies;

	private final CoverageRepository coverages;

	private final Ledger ledger;

	private final Statements statements;

	private final PolicyHistory history;

	private final JdbcClient jdbc;

	private final BusinessClock clock;

	Explanations(Policies policies, CoverageRepository coverages, Ledger ledger, Statements statements,
			PolicyHistory history, JdbcClient jdbc, BusinessClock clock) {
		this.policies = policies;
		this.coverages = coverages;
		this.ledger = ledger;
		this.statements = statements;
		this.history = history;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	Explanation of(AppUser user, long entryId) {
		long policyId = jdbc.sql("select policy_id from ledger_entries where id = ?")
			.param(entryId)
			.query(Long.class)
			.optional()
			.orElseThrow(ApiException::notFound);
		Policy policy = policies.visible(user, policyId);

		Map<Long, String> coverageNames = new HashMap<>();
		Set<Long> mainVersions = new HashSet<>();
		coverages.versions(policyId).forEach(each -> {
			coverageNames.put(each.version().getId(), each.coverage().getName());
			if (each.coverage().isMainCover()) {
				mainVersions.add(each.version().getId());
			}
		});
		List<LedgerEntry> all = ledger.entries(policyId);
		LedgerEntry entry = find(all, each -> each.id() == entryId);
		LedgerEntry reversed = find(all, each -> Objects.equals(each.id(), entry.reversesId()));
		LedgerEntry reversal = find(all, each -> Objects.equals(each.reversesId(), entryId));
		String coverage = coverageNames.get(entry.coverageVersionId());
		Event event = history.event(policyId, entry.eventId());
		boolean corrected = event.type() == EventType.DATE_CORRECTED || event.type() == EventType.PRICE_CORRECTED;
		// A reversal repeats the old calculation, so its price is the old one too.
		String priceFormula = mainVersions.contains(entry.coverageVersionId())
				? priceFormula(policy, reversed == null ? entry : reversed) : null;
		return new Explanation(entryId, entry.type(), title(entry, coverageNames), entry.amount(),
				reversal == null ? words(entry, reversed, coverage) : wordsOfReversed(entry, reversal, coverage),
				entry.calculation().formula(), entry.calculation().unrounded().toPlainString(), priceFormula,
				corrected ? event.details() : List.of(), Statements.effectiveDate(entry), entry.recordedOn(),
				entry.recordedAt(), event.who(), why(entry, event), other(reversed, coverageNames),
				other(reversal, coverageNames),
				settled(policyId, statements.settled(policyId).get(entryId)));
	}

	/** Null rather than a calculation that leads to another price than the one in the entry. */
	private String priceFormula(Policy policy, LedgerEntry entry) {
		BasePremium price = history.priceAfter(policy, entry.eventId());
		return price.yearlyPrice().equals(((Proration) entry.calculation()).yearlyPrice()) ? price.formula() : null;
	}

	/** The reason of the event behind a first charge says why it was signed on paper, not why it costs money. */
	private static String why(LedgerEntry entry, Event event) {
		return switch (entry.type()) {
			case PREMIUM -> "Charged when the policy was signed.";
			case ENDORSEMENT -> "Charged when the added coverage was signed.";
			default -> event.reason();
		};
	}

	private static LedgerEntry find(List<LedgerEntry> entries, Predicate<LedgerEntry> which) {
		return entries.stream().filter(which).findFirst().orElse(null);
	}

	private static Other other(LedgerEntry entry, Map<Long, String> coverageNames) {
		return entry == null ? null
				: new Other(entry.id(), title(entry, coverageNames), entry.amount(), entry.recordedOn());
	}

	private Settled settled(long policyId, SettledBy by) {
		return statements.money(policyId)
			.stream()
			.filter(money -> by != null && money.kind() == by.kind() && money.id() == by.id())
			.findFirst()
			.map(money -> new Settled(money.kind(), money.id(), money.card(), clock.dateOf(money.time()),
					money.amount(), money.stripeId(), money.demo()))
			.orElse(null);
	}

	/** The same first words as on the statement. */
	private static String title(LedgerEntry entry, Map<Long, String> coverageNames) {
		String what = switch (entry.type()) {
			case PREMIUM, ENDORSEMENT -> "Charge";
			// Its amount is the opposite of what it takes back.
			case REVERSAL -> entry.amount().signum() < 0 ? "Reversal of the charge" : "Reversal of the credit";
			case REBILL -> "Corrected charge";
			case CANCELLATION_CREDIT -> "Credit for unused days";
			case EARLY_CANCELLATION_FEE -> "Early cancellation fee";
		};
		String coverage = coverageNames.get(entry.coverageVersionId());
		if (coverage != null) {
			return what + ": " + coverage;
		}
		return entry.type() == EntryType.REVERSAL ? "Reversal of the early cancellation fee" : what;
	}

	/** @param reversed what a reversal takes back, otherwise null */
	private static String words(LedgerEntry entry, LedgerEntry reversed, String coverage) {
		return switch (entry.type()) {
			case PREMIUM, ENDORSEMENT, REBILL -> "You pay for " + days(entry, " of " + coverage) + ".";
			case CANCELLATION_CREDIT ->
				"You get money back for " + days(entry, " of " + coverage + " that you no longer use") + ".";
			case EARLY_CANCELLATION_FEE -> {
				Percentage fee = (Percentage) entry.calculation();
				yield "You pay a fee because you cancelled early. It is " + fee.percent().toPlainString() + "% of the "
						+ Wording.money(fee.base()) + " credit for unused days.";
			}
			case REVERSAL -> switch (reversed.type()) {
				case CANCELLATION_CREDIT -> "This takes back the credit of " + Wording.money(reversed.amount().abs())
						+ " for " + days(entry, " of " + coverage) + ".";
				case EARLY_CANCELLATION_FEE ->
					"This takes back the early cancellation fee of " + Wording.money(reversed.amount()) + ".";
				default -> "This takes back the charge of " + Wording.money(reversed.amount()) + " for "
						+ days(entry, " of " + coverage) + ".";
			};
		};
	}

	/** Like: This was the charge for 200 days of Liquor liability, from Oct 8, 2026. It was taken back on Oct 28, 2026. */
	private static String wordsOfReversed(LedgerEntry entry, LedgerEntry reversal, String coverage) {
		String what = switch (entry.calculation()) {
			case Proration days when entry.type() == EntryType.CANCELLATION_CREDIT ->
				"credit for " + count(days, "unused day") + " of " + coverage + ", from " + Wording.date(days.from());
			case Proration days ->
				"charge for " + count(days, "day") + " of " + coverage + ", from " + Wording.date(days.from());
			case Percentage fee -> "early cancellation fee, " + fee.percent().toPlainString() + "% of the "
					+ Wording.money(fee.base()) + " credit for unused days";
		};
		return "This was the " + what + ". It was taken back on " + Wording.date(reversal.recordedOn()) + ".";
	}

	private static String count(Proration proration, String day) {
		return proration.days() + " " + day + (proration.days() == 1 ? "" : "s");
	}

	/** Like: 207 days of Hired and non-owned auto, from Nov 28, 2026 to Jun 23, 2027 */
	private static String days(LedgerEntry entry, String what) {
		Proration proration = (Proration) entry.calculation();
		return count(proration, "day") + what + ", from "
				+ Wording.date(proration.from()) + " to " + Wording.date(proration.to());
	}

}
