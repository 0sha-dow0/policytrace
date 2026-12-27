package com.policytrace.policy;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.web.ApiException;

/** Writes down what was already saved at each call, and then lets the real one do its work. */
@Primary
public class RecordingSettlement implements Settlement {

	private final Settlement real;

	private final JdbcClient jdbc;

	private final List<String> calls = new ArrayList<>();

	private volatile boolean refundIsBeingSent;

	RecordingSettlement(@Qualifier("refundSettlement") Settlement real, JdbcClient jdbc) {
		this.real = real;
		this.jdbc = jdbc;
	}

	@Override
	public void beforeChange(long policyId, long eventId) {
		note("before: " + saved(policyId, eventId));
		if (refundIsBeingSent) {
			throw ApiException
				.notPossibleNow("A refund is being sent right now. Please try again when it has finished.");
		}
		real.beforeChange(policyId, eventId);
	}

	@Override
	public void afterChange(long policyId, long eventId) {
		note("after: " + saved(policyId, eventId));
		real.afterChange(policyId, eventId);
	}

	/** Only this holds the lock of the list. The real work waits for database locks. */
	private synchronized void note(String call) {
		calls.add(call);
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
