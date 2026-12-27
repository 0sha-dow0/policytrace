package com.policytrace.policy;

import java.util.ArrayList;
import java.util.List;

import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.web.ApiException;

/** Writes down what was already saved at each call. */
@Primary
public class RecordingSettlement implements Settlement {

	private final JdbcClient jdbc;

	private final List<String> calls = new ArrayList<>();

	private boolean refundIsBeingSent;

	RecordingSettlement(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public synchronized void beforeChange(long policyId, long eventId) {
		calls.add("before: " + saved(policyId, eventId));
		if (refundIsBeingSent) {
			throw ApiException
				.notPossibleNow("A refund is being sent right now. Please try again when it has finished.");
		}
	}

	@Override
	public synchronized void afterChange(long policyId, long eventId) {
		calls.add("after: " + saved(policyId, eventId));
	}

	private String saved(long policyId, long eventId) {
		return jdbc.sql("""
				select (select type from policy_events where id = :event and policy_id = :policy)
					|| ', versions ' || (select count(*) from coverage_versions v
						join coverages c on c.id = v.coverage_id where c.policy_id = :policy)
					|| ', entries ' || (select count(*) from ledger_entries where policy_id = :policy)
					|| ', documents ' || (select count(*) from documents where policy_id = :policy)
				""").param("event", eventId).param("policy", policyId).query(String.class).single();
	}

	synchronized List<String> calls() {
		return List.copyOf(calls);
	}

	synchronized void refundIsBeingSent() {
		refundIsBeingSent = true;
	}

	public synchronized void reset() {
		calls.clear();
		refundIsBeingSent = false;
	}

}
