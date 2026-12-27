package com.policytrace.policy;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;

/** The history of a policy: what was done, by whom and why. Saved together with the change, and only added to. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class PolicyEvents {

	/** @param sentence what the customer reads */
	public record Corrected(LocalDate recordedOn, String sentence) {
	}

	private final JdbcClient jdbc;

	private final JsonMapper json;

	private final BusinessClock clock;

	PolicyEvents(JdbcClient jdbc, JsonMapper json, BusinessClock clock) {
		this.jdbc = jdbc;
		this.json = json;
		this.clock = clock;
	}

	/** @return the id of the event, which ledger entries point to */
	public long byPerson(long policyId, EventType type, long userId, String reason, Map<String, ?> details) {
		return insert(policyId, type, userId, null, reason, details);
	}

	/** @param service a tag such as service:stripe */
	public long byService(long policyId, EventType type, String service, String reason, Map<String, ?> details) {
		return insert(policyId, type, null, service, reason, details);
	}

	/** The corrections of dates and prices, newest first, each with the sentence saved when it was made. */
	List<Corrected> corrections(long policyId) {
		return jdbc.sql("""
				select recorded_on, details ->> 'sentence' as sentence from policy_events
				where policy_id = ? and type in ('DATE_CORRECTED', 'PRICE_CORRECTED')
				order by id desc
				""").param(policyId).query(Corrected.class).list();
	}

	private long insert(long policyId, EventType type, Long userId, String service, String reason,
			Map<String, ?> details) {
		return jdbc.sql("""
				insert into policy_events (policy_id, type, actor_id, actor_service, recorded_on, recorded_at, reason,
					details)
				values (:policyId, :type, :userId, :service, :today, :now, :reason, cast(:details as jsonb))
				returning id
				""")
			.param("policyId", policyId)
			.param("type", type.name())
			.param("userId", userId)
			.param("service", service)
			.param("today", clock.today())
			.param("now", clock.now().atOffset(ZoneOffset.UTC))
			.param("reason", reason)
			.param("details", details.isEmpty() ? null : json.writeValueAsString(details))
			.query(Long.class)
			.single();
	}

}
