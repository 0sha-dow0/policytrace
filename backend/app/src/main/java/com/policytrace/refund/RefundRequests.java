package com.policytrace.refund;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.policy.EventType;
import com.policytrace.policy.PolicyEvents;
import com.policytrace.pricing.Total;
import com.policytrace.web.ApiException;

/** Asking for a refund and taking that back, as part of a change to a policy. The policy must be locked. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class RefundRequests {

	private final RefundRepository refunds;

	private final Ledger ledger;

	private final PolicyEvents events;

	private final JdbcClient jdbc;

	private final BusinessClock clock;

	RefundRequests(RefundRepository refunds, Ledger ledger, PolicyEvents events, JdbcClient jdbc,
			BusinessClock clock) {
		this.refunds = refunds;
		this.ledger = ledger;
		this.events = events;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/** Nothing about the money may change while Stripe is sending some of it. */
	public void checkNoneIsBeingSent(long policyId) {
		if (refunds.findOpen(policyId).filter(refund -> refund.getStatus() == RefundStatus.PROCESSING).isPresent()) {
			throw ApiException
				.notPossibleNow("A refund is being sent right now. Please try again when it has finished.");
		}
	}

	/** Reserves all open lines, when together they are a credit. The amount is minus the sum of exactly these lines. */
	void start(long policyId, long change) {
		List<LedgerEntry> lines = ledger.openLines(policyId);
		BigDecimal amount = Total.of(lines.stream().map(LedgerEntry::amount).toList()).negate();
		if (amount.signum() <= 0) {
			return;
		}
		Refund refund = refunds.saveAndFlush(new Refund(policyId, amount,
				lines.stream().map(LedgerEntry::id).collect(Collectors.toSet()), clock.shownTime()));
		event(refund, EventType.REFUND_REQUESTED, change);
	}

	/** The amount is about to change, so a request that waits for a card is closed. Its lines are open again. */
	void closeWaiting(long policyId, long change) {
		checkNoneIsBeingSent(policyId);
		refunds.findOpen(policyId).ifPresent(refund -> {
			refund.closed(clock.now());
			// The ledger reads with plain SQL.
			refunds.flush();
			event(refund, EventType.REFUND_CLOSED, change);
		});
	}

	boolean closedOneFor(long change) {
		return jdbc.sql("""
				select exists (select 1 from policy_events e join policy_events c on c.policy_id = e.policy_id
					where c.id = :change and e.type = 'REFUND_CLOSED' and e.details ->> 'change' = :changeText)
				""")
			.param("change", change)
			.param("changeText", String.valueOf(change))
			.query(Boolean.class)
			.single();
	}

	/** It happened because of the change, so it has the same author. */
	private void event(Refund refund, EventType type, long change) {
		record Author(Long person, String service) {
		}
		Author author = jdbc.sql("select actor_id, actor_service from policy_events where id = :id")
			.param("id", change)
			.query((rs, row) -> new Author(rs.getObject("actor_id", Long.class), rs.getString("actor_service")))
			.single();
		Map<String, Object> details = Map.of("refund", refund.getId(), "amount", refund.getAmount(), "change", change);
		if (author.person() != null) {
			events.byPerson(refund.getPolicyId(), type, author.person(), null, details);
		}
		else {
			events.byService(refund.getPolicyId(), type, author.service(), null, details);
		}
	}

}
