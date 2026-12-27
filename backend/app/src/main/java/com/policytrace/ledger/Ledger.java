package com.policytrace.ledger;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import com.policytrace.BusinessClock;
import com.policytrace.pricing.AccountSummary;
import com.policytrace.pricing.AccountSummary.LineState;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.DateCorrection;
import com.policytrace.pricing.PriceCorrection;
import com.policytrace.pricing.Proration;

/**
 * The only code that writes money records. It can add entries, never change or remove one.
 *
 * <p>Every writing method needs a transaction that is already open, because an entry is saved together with the
 * action behind it, or not at all. It locks the policy before it reads anything, so two changes to one policy
 * wait for each other and the second one sees what the first one did.
 *
 * <p>Wrong arguments give an IllegalArgumentException. When the arguments are fine but the entries do not allow
 * it, or no longer do, it is a LedgerConflictException. Either way nothing is saved.
 */
@Service
public class Ledger {

	/** The state of entry e. A failed or closed payment or refund does not count, so its lines are open again. */
	private static final String STATE = """
			case
				when exists (select 1 from payment_lines l join payments p on p.id = l.payment_id
						where l.ledger_entry_id = e.id and p.status = 'SUCCEEDED')
					or exists (select 1 from refund_lines l join refunds r on r.id = l.refund_id
						where l.ledger_entry_id = e.id and r.status = 'SUCCEEDED')
					then 'SETTLED'
				when exists (select 1 from payment_lines l join payments p on p.id = l.payment_id
						where l.ledger_entry_id = e.id and p.status = 'PENDING')
					or exists (select 1 from refund_lines l join refunds r on r.id = l.refund_id
						where l.ledger_entry_id = e.id and r.status in ('WAITING_FOR_CARD', 'PROCESSING'))
					then 'IN_PROGRESS'
				else 'OPEN'
			end
			""";

	private final JdbcClient jdbc;

	private final BusinessClock clock;

	Ledger(JdbcClient jdbc, BusinessClock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/**
	 * Saves one charge or credit. Nothing counts twice: a second one is refused until the first one is reversed.
	 *
	 * @param coverageVersionId null only for the early cancellation fee, which belongs to the whole policy
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public LedgerEntry post(long policyId, Long coverageVersionId, long eventId, EntryType type, Charge charge,
			LocalDate recordedOn) {
		Assert.notNull(type, "The entry type is missing.");
		Assert.notNull(charge, "The charge is missing.");
		lock(policyId);
		requireEvent(eventId, policyId);
		switch (type) {
			case PREMIUM, ENDORSEMENT -> checkFirstCharge(charge, version(coverageVersionId, policyId));
			case CANCELLATION_CREDIT -> checkCredit(charge, version(coverageVersionId, policyId));
			case EARLY_CANCELLATION_FEE -> checkFee(charge, coverageVersionId, policyId);
			case REVERSAL, REBILL ->
				throw new IllegalArgumentException("A " + type + " only comes from a correction or a reversal.");
		}
		return insert(policyId, coverageVersionId, eventId, type, charge, null, recordedOn);
	}

	/**
	 * Takes back the latest valid charge of the coverage and charges it again for the new date.
	 *
	 * @param newVersionId the coverage version with the new date. Both entries belong to it
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void correctDate(long policyId, long newVersionId, long eventId, DateCorrection correction,
			LocalDate recordedOn) {
		Assert.notNull(correction, "The correction is missing.");
		correct(policyId, newVersionId, eventId, correction.reversal(), correction.rebill(), recordedOn);
	}

	/**
	 * The same for another yearly price. The new price must already be saved on the coverage.
	 *
	 * @param newVersionId a new version of the coverage, with the same date as before
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void correctPrice(long policyId, long newVersionId, long eventId, PriceCorrection correction,
			LocalDate recordedOn) {
		Assert.notNull(correction, "The correction is missing.");
		correct(policyId, newVersionId, eventId, correction.reversal(), correction.rebill(), recordedOn);
	}

	private void correct(long policyId, long newVersionId, long eventId, Charge reversal, Charge rebill,
			LocalDate recordedOn) {
		lock(policyId);
		requireEvent(eventId, policyId);
		Version newVersion = version(newVersionId, policyId);
		LedgerEntry latest = latestCharge(newVersion.coverageId())
			.orElseThrow(() -> new LedgerConflictException("This coverage has no charge to correct."));
		if (!reversal.equals(latest.charge().reversed())) {
			throw new LedgerConflictException("The latest charge is not the one this correction was calculated from.");
		}
		checkMatches(rebill, newVersion);
		insert(policyId, newVersionId, eventId, EntryType.REVERSAL, reversal, latest.id(), recordedOn);
		insert(policyId, newVersionId, eventId, EntryType.REBILL, rebill, null, recordedOn);
	}

	/** Cancels an entry with the opposite amount. Works once per entry, and never on a reversal. */
	@Transactional(propagation = Propagation.MANDATORY)
	public LedgerEntry reverse(long policyId, long entryId, long eventId, LocalDate recordedOn) {
		lock(policyId);
		requireEvent(eventId, policyId);
		LedgerEntry entry = jdbc.sql("select * from ledger_entries where id = :id and policy_id = :policyId")
			.param("id", entryId)
			.param("policyId", policyId)
			.query(Ledger::entry)
			.optional()
			.orElseThrow(() -> new IllegalArgumentException(
					"Policy " + policyId + " has no ledger entry " + entryId + "."));
		if (entry.type() == EntryType.REVERSAL) {
			throw new IllegalArgumentException("A reversal cannot be reversed.");
		}
		if (isReversed(entryId)) {
			throw new LedgerConflictException("This entry was already reversed.");
		}
		return insert(policyId, entry.coverageVersionId(), eventId, EntryType.REVERSAL, entry.charge().reversed(),
				entry.id(), recordedOn);
	}

	/** The newest charge of any version of the coverage that has not been reversed. */
	public Optional<LedgerEntry> latestCharge(long coverageId) {
		return latestValid(coverageId, EntryType.PREMIUM, EntryType.ENDORSEMENT, EntryType.REBILL);
	}

	/** In the order they were saved. */
	public List<LedgerEntry> entries(long policyId) {
		return jdbc.sql("select * from ledger_entries where policy_id = :policyId order by id")
			.param("policyId", policyId)
			.query(Ledger::entry)
			.list();
	}

	/** Entries that no successful payment or refund has settled and none under way has reserved. */
	public List<LedgerEntry> openLines(long policyId) {
		return jdbc.sql("select e.* from ledger_entries e where e.policy_id = :policyId and " + STATE
				+ " = 'OPEN' order by e.id")
			.param("policyId", policyId)
			.query(Ledger::entry)
			.list();
	}

	/** What the customer owes on one policy. */
	public AccountSummary summary(long policyId) {
		return summaries(List.of(policyId)).get(policyId);
	}

	/**
	 * What the customers owe on several policies. One query on purpose. With several, a payment that succeeds in
	 * between would be counted in one number and not in the other, and the totals would not agree. It also keeps
	 * the policy list fast.
	 */
	public Map<Long, AccountSummary> summaries(Collection<Long> policyIds) {
		if (policyIds.isEmpty()) {
			return Map.of();
		}
		record Row(long policyId, String kind, BigDecimal amount) {
		}
		List<Row> rows = jdbc.sql("select e.policy_id, " + STATE + """
				as kind, e.amount from ledger_entries e where e.policy_id in (:policyIds)
				union all
				select policy_id, 'PAID', sum(amount) from payments
				where policy_id in (:policyIds) and status = 'SUCCEEDED' group by policy_id
				union all
				select policy_id, 'REFUNDED', sum(amount) from refunds
				where policy_id in (:policyIds) and status = 'SUCCEEDED' group by policy_id
				""")
			.param("policyIds", policyIds)
			.query((rs, n) -> new Row(rs.getLong("policy_id"), rs.getString("kind"), rs.getBigDecimal("amount")))
			.list();

		Map<Long, List<AccountSummary.Line>> lines = new HashMap<>();
		Map<Long, BigDecimal> paid = new HashMap<>();
		Map<Long, BigDecimal> refunded = new HashMap<>();
		for (Row row : rows) {
			switch (row.kind()) {
				case "PAID" -> paid.put(row.policyId(), row.amount());
				case "REFUNDED" -> refunded.put(row.policyId(), row.amount());
				default -> lines.computeIfAbsent(row.policyId(), id -> new ArrayList<>())
					.add(new AccountSummary.Line(row.amount(), LineState.valueOf(row.kind())));
			}
		}
		Map<Long, AccountSummary> summaries = new HashMap<>();
		for (Long id : policyIds) {
			summaries.put(id, AccountSummary.of(lines.getOrDefault(id, List.of()),
					paid.getOrDefault(id, BigDecimal.ZERO), refunded.getOrDefault(id, BigDecimal.ZERO)));
		}
		return summaries;
	}

	private void checkFirstCharge(Charge charge, Version version) {
		checkMatches(charge, version);
		if (latestCharge(version.coverageId()).isPresent()) {
			throw new LedgerConflictException("This coverage was already charged.");
		}
	}

	private void checkCredit(Charge credit, Version version) {
		Assert.isTrue(credit.amount().signum() < 0, "A cancellation credit must be below zero.");
		// Not the start date: a credit starts on the cancellation date or later.
		Assert.isTrue(
				credit.calculation() instanceof Proration proration
						&& proration.yearlyPrice().equals(version.yearlyPrice())
						&& proration.to().equals(version.policyEnd()),
				"The credit does not match the yearly price of its coverage and the end date of the policy.");
		LedgerEntry charge = latestCharge(version.coverageId())
			.orElseThrow(() -> new LedgerConflictException("This coverage has no charge to give back."));
		// Happens when the date is corrected after the credit was calculated.
		if (credit.amount().abs().compareTo(charge.amount()) > 0) {
			throw new LedgerConflictException("The credit is larger than the charge it gives back.");
		}
		if (latestValid(version.coverageId(), EntryType.CANCELLATION_CREDIT).isPresent()) {
			throw new LedgerConflictException("This coverage was already credited.");
		}
	}

	private void checkFee(Charge fee, Long coverageVersionId, long policyId) {
		Assert.isNull(coverageVersionId,
				"The early cancellation fee belongs to the whole policy, not to one coverage.");
		Assert.isTrue(fee.amount().signum() > 0, "A charge must be above zero.");
		boolean charged = entries(policyId).stream()
			.anyMatch(entry -> entry.type() == EntryType.EARLY_CANCELLATION_FEE && !isReversed(entry.id()));
		if (charged) {
			throw new LedgerConflictException("This policy already has an early cancellation fee.");
		}
	}

	/** The formula people see must have the dates and the price of the coverage it is for. */
	private static void checkMatches(Charge charge, Version version) {
		Assert.isTrue(charge.amount().signum() > 0, "A charge must be above zero.");
		Assert.isTrue(
				charge.calculation() instanceof Proration proration
						&& proration.from().equals(version.effectiveDate())
						&& proration.to().equals(version.policyEnd())
						&& proration.yearlyPrice().equals(version.yearlyPrice()),
				"The charge does not match the dates and the yearly price of its coverage.");
	}

	private Optional<LedgerEntry> latestValid(long coverageId, EntryType... types) {
		return jdbc.sql("""
				select e.* from ledger_entries e
				join coverage_versions v on v.id = e.coverage_version_id
				where v.coverage_id = :coverageId
					and e.type in (:types)
					and not exists (select 1 from ledger_entries r where r.reverses_id = e.id)
				order by e.id desc
				limit 1
				""")
			.param("coverageId", coverageId)
			.param("types", Stream.of(types).map(EntryType::name).toList())
			.query(Ledger::entry)
			.optional();
	}

	/**
	 * "No key update" is the lock that a normal UPDATE takes. A plain FOR UPDATE also waits for transactions that
	 * have saved a row pointing to the policy, such as an event. Two of those would then block each other.
	 */
	private void lock(long policyId) {
		jdbc.sql("select id from policies where id = :id for no key update")
			.param("id", policyId)
			.query(Long.class)
			.optional()
			.orElseThrow(() -> new IllegalArgumentException("There is no policy " + policyId + "."));
	}

	private void requireEvent(long eventId, long policyId) {
		jdbc.sql("select id from policy_events where id = :id and policy_id = :policyId")
			.param("id", eventId)
			.param("policyId", policyId)
			.query(Long.class)
			.optional()
			.orElseThrow(() -> new IllegalArgumentException(
					"Policy " + policyId + " has no event " + eventId + "."));
	}

	/** A coverage version, with the yearly price of its coverage and the end date of its policy. */
	private record Version(long coverageId, LocalDate effectiveDate, BigDecimal yearlyPrice, LocalDate policyEnd) {
	}

	private Version version(Long versionId, long policyId) {
		Assert.notNull(versionId, "The coverage version is missing.");
		return jdbc.sql("""
				select c.id, v.effective_date, c.annual_price, p.end_date from coverages c
				join coverage_versions v on v.coverage_id = c.id
				join policies p on p.id = c.policy_id
				where v.id = :versionId and c.policy_id = :policyId
				""")
			.param("versionId", versionId)
			.param("policyId", policyId)
			.query((rs, row) -> new Version(rs.getLong("id"), rs.getObject("effective_date", LocalDate.class),
					rs.getBigDecimal("annual_price"), rs.getObject("end_date", LocalDate.class)))
			.optional()
			.orElseThrow(() -> new IllegalArgumentException(
					"Policy " + policyId + " has no coverage version " + versionId + "."));
	}

	private boolean isReversed(long entryId) {
		return jdbc.sql("select exists (select 1 from ledger_entries where reverses_id = :id)")
			.param("id", entryId)
			.query(Boolean.class)
			.single();
	}

	private LedgerEntry insert(long policyId, Long coverageVersionId, long eventId, EntryType type, Charge charge,
			Long reversesId, LocalDate recordedOn) {
		Assert.notNull(recordedOn, "The business date is missing.");
		return jdbc.sql("""
				insert into ledger_entries (policy_id, coverage_version_id, event_id, type, amount, reverses_id,
					calculation, recorded_on, recorded_at)
				values (:policyId, :coverageVersionId, :eventId, :type, :amount, :reversesId,
					cast(:calculation as jsonb), :recordedOn, :recordedAt)
				returning *
				""")
			.param("policyId", policyId)
			.param("coverageVersionId", coverageVersionId)
			.param("eventId", eventId)
			.param("type", type.name())
			.param("amount", charge.amount())
			.param("reversesId", reversesId)
			.param("calculation", CalculationJson.write(charge.calculation()))
			.param("recordedOn", recordedOn)
			.param("recordedAt", clock.now().atOffset(ZoneOffset.UTC))
			.query(Ledger::entry)
			.single();
	}

	private static LedgerEntry entry(ResultSet rs, int row) throws SQLException {
		return new LedgerEntry(rs.getLong("id"), rs.getLong("policy_id"),
				rs.getObject("coverage_version_id", Long.class), rs.getLong("event_id"),
				EntryType.valueOf(rs.getString("type")), rs.getBigDecimal("amount"),
				rs.getObject("reverses_id", Long.class), CalculationJson.read(rs.getString("calculation")),
				rs.getObject("recorded_on", LocalDate.class),
				rs.getObject("recorded_at", OffsetDateTime.class).toInstant());
	}

}
