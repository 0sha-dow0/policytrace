package com.policytrace.web;

import java.util.Map;

import org.springframework.http.HttpStatus;

/** Thrown by application code to return a specific status and error code. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;

	private final String code;

	private final Map<String, String> fields;

	public ApiException(HttpStatus status, String code, String message) {
		this(status, code, message, Map.of());
	}

	public ApiException(HttpStatus status, String code, String message, Map<String, String> fields) {
		super(message);
		this.status = status;
		this.code = code;
		this.fields = fields;
	}

	/** Also for another customer's record, so nobody learns that it exists. */
	public static ApiException notFound() {
		ApiError error = ApiError.forStatus(HttpStatus.NOT_FOUND);
		return new ApiException(HttpStatus.NOT_FOUND, error.code(), error.message());
	}

	public static ApiException invalid(String field, String message) {
		ApiError error = ApiError.validationFailed(Map.of(field, message));
		return new ApiException(HttpStatus.BAD_REQUEST, error.code(), error.message(), error.fields());
	}

	/** @param reason a plain sentence that says why */
	public static ApiException notPossibleNow(String reason) {
		return new ApiException(HttpStatus.CONFLICT, "NOT_POSSIBLE_NOW", reason);
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

	public Map<String, String> fields() {
		return fields;
	}

}
