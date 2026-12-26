package com.policytrace.web;

import java.util.Map;

/** The one error shape the API returns: a stable code, a sentence for people, and per-field messages. */
public record ApiError(String code, String message, Map<String, String> fields) {

	public static ApiError of(String code, String message) {
		return new ApiError(code, message, Map.of());
	}

}
