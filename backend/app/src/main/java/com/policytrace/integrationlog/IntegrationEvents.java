package com.policytrace.integrationlog;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;

/** Saves the integration log in the table integration_events. Rows are only added. */
@Component
public class IntegrationEvents implements IntegrationLog {

	private static final int PAGE_SIZE = 50;

	@Schema(name = "IntegrationEvent")
	record Event(long id, Instant createdAt, String service, String direction, String action, String externalId,
			String result, String summary) {
	}

	/** @param next ask for what is before this one, or null when there is nothing more */
	record Page(List<Event> events, Long next) {
	}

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

	/** Newest first. */
	Page page(long before) {
		// One more than we show, to know whether there is a next page.
		List<Event> found = jdbc.sql("""
				select id, created_at, service, direction, action, external_id, result, summary from integration_events
				where id < ? order by id desc limit ?
				""")
			.params(before, PAGE_SIZE + 1)
			.query((rs, row) -> new Event(rs.getLong("id"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
					rs.getString("service"), rs.getString("direction"), rs.getString("action"),
					rs.getString("external_id"), rs.getString("result"), rs.getString("summary")))
			.list();
		return found.size() <= PAGE_SIZE ? new Page(found, null)
				: new Page(found.subList(0, PAGE_SIZE), found.get(PAGE_SIZE - 1).id());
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
