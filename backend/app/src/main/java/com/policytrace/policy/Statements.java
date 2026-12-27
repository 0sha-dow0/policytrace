package com.policytrace.policy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;
import com.policytrace.auth.AppUser;
import com.policytrace.ledger.EntryType;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.pricing.Proration;
import com.policytrace.pricing.Total;

/**
 * Every charge, credit, payment and refund of a policy, oldest first, with the balance after each. Only reads, and
 * sees the database as it was at one moment.
 */
@Component
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class Statements {

	public enum Kind {

		ENTRY, PAYMENT, REFUND

	}

	/** The names are the contract with the frontend. */
	public record Statement(List<Line> lines, BigDecimal balance) {
	}

	/**
	 * @param effectiveDate the first day the amount is for
	 * @param settledBy the payment or refund that this entry was part of
	 * @param reason why an amount was corrected, taken back or given back. A first charge has none
	 * @param balance the total up to this line
	 * @param stripeId only for a payment or a refund
	 * @param demo loaded as demo data, so Stripe shows another date
	 */
	public record Line(Kind kind, long id, LocalDate date, EntryType type, String title, LocalDate effectiveDate,
			BigDecimal amount, String formula, Long reversesId, SettledBy settledBy, String reason,
			BigDecimal balance, String stripeId, boolean demo) {

		private Line with(BigDecimal newBalance) {
			return new Line(kind, id, date, type, title, effectiveDate, amount, formula, reversesId, settledBy, reason,
					newBalance, stripeId, demo);
		}
	}

	public record SettledBy(Kind kind, long id) {
	}

	private record Dated(Line line, Instant time) {
	}

	/**
	 * A payment or a refund that succeeded.
	 *
	 * @param card like: Visa ending in 4242. A refund can have more than one
	 * @param stripeId a refund to more than one payment has more than one
	 */
	record Money(Kind kind, long id, BigDecimal amount, String card, String stripeId, boolean demo, Instant time) {

		private String title() {
			String what = kind == Kind.PAYMENT ? "Payment" : "Refund";
			return card == null ? what : what + ", " + card;
		}
	}

	private final Policies policies;

	private final CoverageRepository coverages;

	private final Ledger ledger;

	private final JdbcClient jdbc;

	private final BusinessClock clock;

	Statements(Policies policies, CoverageRepository coverages, Ledger ledger, JdbcClient jdbc, BusinessClock clock) {
		this.policies = policies;
		this.coverages = coverages;
		this.ledger = ledger;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	Statement of(AppUser user, long policyId) {
		return of(policies.visible(user, policyId).getId());
	}

	public Statement of(long policyId) {
		List<Dated> all = new ArrayList<>(entries(policyId));
		money(policyId).forEach(each -> all.add(moved(each)));
		// By day first, because the time of a pre-loaded entry is when it was loaded. A pre-loaded payment has the time
		// of its story, so it goes to the end of its day. At the same moment, a charge comes before its payment.
		all.sort(Comparator.comparing((Dated each) -> each.line().date())
			.thenComparing(each -> each.line().demo())
			.thenComparing(Dated::time)
			.thenComparing(each -> each.line().kind())
			.thenComparing(each -> each.line().id()));

		List<BigDecimal> balances = Total.running(all.stream().map(each -> each.line().amount()).toList());
		List<Line> lines = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			lines.add(all.get(i).line().with(balances.get(i)));
		}
		return new Statement(lines, ledger.summary(policyId).balance());
	}

	private List<Dated> entries(long policyId) {
		Map<Long, String> coverageNames = new HashMap<>();
		coverages.versions(policyId)
			.forEach(each -> coverageNames.put(each.version().getId(), each.coverage().getName()));
		Map<Long, SettledBy> settled = settled(policyId);
		Map<Long, String> reasons = new HashMap<>();
		jdbc.sql("select id, reason from policy_events where policy_id = ?")
			.param(policyId)
			.query(rs -> {
				reasons.put(rs.getLong("id"), rs.getString("reason"));
			});
		return ledger.entries(policyId)
			.stream()
			.map(entry -> new Dated(new Line(Kind.ENTRY, entry.id(), entry.recordedOn(), entry.type(),
					entry.coverageVersionId() == null ? "Early cancellation fee"
							: coverageNames.get(entry.coverageVersionId()),
					effectiveDate(entry), entry.amount(), entry.calculation().formula(), entry.reversesId(),
					settled.get(entry.id()), isFirstCharge(entry) ? null : reasons.get(entry.eventId()), null,
					null, false), entry.recordedAt()))
			.toList();
	}

	/** The reason of its event would be why it was signed on paper, which says nothing about the money. */
	static boolean isFirstCharge(LedgerEntry entry) {
		return entry.type() == EntryType.PREMIUM || entry.type() == EntryType.ENDORSEMENT;
	}

	/** From the calculation, so a reversal shows the old day that its formula counts from. */
	static LocalDate effectiveDate(LedgerEntry entry) {
		return entry.calculation() instanceof Proration days ? days.from() : null;
	}

	/** For each entry, the payment or refund that settled it. */
	Map<Long, SettledBy> settled(long policyId) {
		Map<Long, SettledBy> settled = new HashMap<>();
		jdbc.sql("""
				select l.ledger_entry_id, 'PAYMENT' as kind, p.id from payment_lines l
				join payments p on p.id = l.payment_id where p.policy_id = :policyId and p.status = 'SUCCEEDED'
				union all
				select l.ledger_entry_id, 'REFUND', r.id from refund_lines l
				join refunds r on r.id = l.refund_id where r.policy_id = :policyId and r.status = 'SUCCEEDED'
				""")
			.param("policyId", policyId)
			.query(rs -> {
				settled.put(rs.getLong("ledger_entry_id"),
						new SettledBy(Kind.valueOf(rs.getString("kind")), rs.getLong("id")));
			});
		return settled;
	}

	/** One for each refund, also when it went to more than one card. */
	List<Money> money(long policyId) {
		return jdbc.sql("""
				select 'PAYMENT' as kind, id, amount, completed_at, demo, card_brand, card_last4,
					stripe_payment_intent_id as stripe_id, id as part
				from payments where policy_id = :policyId and status = 'SUCCEEDED'
				union all
				select 'REFUND', r.id, r.amount, r.completed_at, r.demo, p.card_brand, p.card_last4,
					t.stripe_refund_id, t.id
				from refunds r
				left join refund_parts t on t.refund_id = r.id
				left join payments p on p.id = t.payment_id
				where r.policy_id = :policyId and r.status = 'SUCCEEDED'
				order by kind, id, part
				""")
			.param("policyId", policyId)
			.query((rs, row) -> new Money(Kind.valueOf(rs.getString("kind")), rs.getLong("id"),
					rs.getBigDecimal("amount"), card(rs.getString("card_brand"), rs.getString("card_last4")),
					rs.getString("stripe_id"), rs.getBoolean("demo"),
					rs.getObject("completed_at", OffsetDateTime.class).toInstant()))
			.list()
			.stream()
			.collect(Collectors.toMap(each -> new SettledBy(each.kind(), each.id()), each -> each,
					(one, other) -> new Money(one.kind(), one.id(), one.amount(), join(one.card(), other.card(), " and "),
							join(one.stripeId(), other.stripeId(), ", "), one.demo(), one.time()),
					LinkedHashMap::new))
			.values()
			.stream()
			.toList();
	}

	private static String join(String one, String other, String between) {
		return other == null || one != null && one.contains(other) ? one : one == null ? other : one + between + other;
	}

	private Dated moved(Money money) {
		return new Dated(new Line(money.kind(), money.id(), clock.dateOf(money.time()), null, money.title(), null,
				money.kind() == Kind.PAYMENT ? money.amount().negate() : money.amount(), null, null, null, null, null,
				money.stripeId(), money.demo()), money.time());
	}

	private static String card(String brand, String last4) {
		return brand == null || last4 == null ? null : brandName(brand) + " ending in " + last4;
	}

	/** Stripe's names for the brands are codes. */
	private static String brandName(String brand) {
		return switch (brand) {
			case "visa" -> "Visa";
			case "mastercard" -> "Mastercard";
			case "amex" -> "American Express";
			case "discover" -> "Discover";
			case "diners" -> "Diners Club";
			case "jcb" -> "JCB";
			case "unionpay" -> "UnionPay";
			default -> "Card";
		};
	}

}
