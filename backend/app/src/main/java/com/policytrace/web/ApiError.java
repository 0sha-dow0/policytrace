package com.policytrace.web;

import java.util.Map;

import org.springframework.http.HttpStatusCode;

/** The one error shape the API returns: a stable code, a sentence for people, and per-field messages. */
public record ApiError(String code, String message, Map<String, String> fields) {

	public static ApiError of(String code, String message) {
		return new ApiError(code, message, Map.of());
	}

	public static ApiError validationFailed(Map<String, String> fields) {
		return new ApiError("VALIDATION_FAILED", "Please fix the highlighted fields.", fields);
	}

	/** The standard answer for a status, when nothing more specific is known. */
	public static ApiError forStatus(HttpStatusCode status) {
		return switch (status.value()) {
			case 401 -> of("UNAUTHENTICATED", "Please log in.");
			case 403 -> of("FORBIDDEN", "You do not have access to this.");
			case 404 -> of("NOT_FOUND", "We could not find that.");
			case 405 -> of("METHOD_NOT_ALLOWED", "This action is not supported here.");
			case 406 -> of("NOT_ACCEPTABLE", "Answers are only available as JSON.");
			case 415 -> of("UNSUPPORTED_MEDIA_TYPE", "The request body must be JSON.");
			default -> status.is4xxClientError()
					? of("BAD_REQUEST", "This request is not valid. Please check it and try again.")
					: of("INTERNAL_ERROR", "Something went wrong on our side. Please try again.");
		};
	}

}
