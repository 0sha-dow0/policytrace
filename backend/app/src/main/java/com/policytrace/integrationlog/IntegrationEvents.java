package com.policytrace.integrationlog;

import java.time.ZoneOffset;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;

/** Saves the integration log in the table integration_events. Rows are only added. */
@Component
public class IntegrationEvents implements IntegrationLog {

	private final JdbcClient jdbc;

	private final BusinessClock clock;

	IntegrationEvents(JdbcClient jdbc, BusinessClock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void sent(String service, String action, String externalId, boolean ok, String summary) {
		insert(service, "OUT", action, externalId, ok ? "OK" : "FAILED", summary);
	}

	/** When the same message is being saved by another request, the insert waits until that one is done. */
	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public boolean received(String service, String action, String messageId, String summary) {
		return insert(service, "IN", action, messageId, "OK", summary);
	}

	/** A message that changes nothing here. */
	@Transactional
	public void ignored(String service, String action, String messageId, String summary) {
		insert(service, "IN", action, messageId, "IGNORED", summary);
	}

	/** @return false when this message is already there */
	private boolean insert(String service, String direction, String action, String externalId, String result,
			String summary) {
		return jdbc.sql("""
				insert into integration_events (service, direction, action, external_id, result, summary, created_at)
				values (:service, :direction, :action, :externalId, :result, :summary, :now)
				on conflict do nothing
				""")
			.param("service", service)
			.param("direction", direction)
			.param("action", action)
			.param("externalId", externalId)
			.param("result", result)
			.param("summary", summary)
			.param("now", clock.now().atOffset(ZoneOffset.UTC))
			.update() == 1;
	}

}
