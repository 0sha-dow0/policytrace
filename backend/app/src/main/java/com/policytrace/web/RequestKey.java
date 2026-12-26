package com.policytrace.web;

import org.springframework.http.HttpStatus;

/**
 * Names one action of one person. The browser makes a new key for each action and keeps it when it repeats the
 * same action.
 *
 * @param action method and path, for example POST /api/policies
 */
public record RequestKey(long userId, String key, String action) {

	public static final String HEADER = "Idempotency-Key";

	private static final int MAX_LENGTH = 100;

	public RequestKey {
		if (key == null || key.isBlank()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_MISSING",
					"This action needs an " + HEADER + " header.");
		}
		if (key.length() > MAX_LENGTH) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "The " + HEADER + " header is too long.");
		}
	}

}
