package com.policytrace.web;

import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Supplier;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.BusinessClock;

/** Remembers the first answer to a request, so repeating the request does nothing twice. */
@Component
public class IdempotencyKeys {

	private final JdbcClient jdbc;

	private final JsonMapper json;

	private final BusinessClock clock;

	IdempotencyKeys(JdbcClient jdbc, JsonMapper json, BusinessClock clock) {
		this.jdbc = jdbc;
		this.json = json;
		this.clock = clock;
	}

	/**
	 * Runs the change and saves its answer in the same transaction, or gives the first answer again. When the same
	 * request is still running, the insert waits for it. After an error everything is rolled back, so the key is
	 * free again.
	 */
	@Transactional
	public <T> T once(RequestKey request, HttpStatus status, Class<T> type, Supplier<T> change) {
		boolean first = jdbc.sql("""
				insert into idempotency_keys (user_id, key, action, response_status, created_at)
				values (:userId, :key, :action, :status, :now)
				on conflict do nothing
				""")
			.param("userId", request.userId())
			.param("key", request.key())
			.param("action", request.action())
			.param("status", status.value())
			.param("now", clock.now().atOffset(ZoneOffset.UTC))
			.update() == 1;
		if (!first) {
			return find(request, type).orElseThrow();
		}
		T answer = change.get();
		jdbc.sql("""
				update idempotency_keys set response_body = cast(:body as jsonb)
				where user_id = :userId and key = :key
				""")
			.param("body", json.writeValueAsString(answer))
			.param("userId", request.userId())
			.param("key", request.key())
			.update();
		return answer;
	}

	/** For actions that ask Stripe before they change anything: no need to ask when the answer is known. */
	public <T> Optional<T> find(RequestKey request, Class<T> type) {
		record Saved(String action, String body) {
		}
		return jdbc.sql("select action, response_body from idempotency_keys where user_id = :userId and key = :key")
			.param("userId", request.userId())
			.param("key", request.key())
			.query((rs, row) -> new Saved(rs.getString("action"), rs.getString("response_body")))
			.optional()
			.map(saved -> {
				if (!saved.action().equals(request.action())) {
					throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
							"This request key was already used for another action.");
				}
				return json.readValue(saved.body(), type);
			});
	}

}
