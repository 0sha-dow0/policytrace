package com.policytrace.web;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.exc.InvalidFormatException;

import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;

/**
 * Turns every exception into an {@link ApiError}. The parent class knows the right status for each kind of
 * caller mistake that Spring detects, so none of them ends up as a 500.
 */
@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler
	ResponseEntity<Object> api(ApiException e, WebRequest request) {
		return handleExceptionInternal(e, new ApiError(e.code(), e.getMessage(), e.fields()), new HttpHeaders(),
				e.status(), request);
	}

	@ExceptionHandler
	ResponseEntity<Object> serviceUnavailable(ServiceUnavailableException e, WebRequest request) {
		String name = e.service().equals(IntegrationLog.STRIPE) ? "Stripe" : "DocuSign";
		return handleExceptionInternal(e,
				ApiError.of(name.toUpperCase(Locale.ROOT) + "_UNAVAILABLE",
						name + " did not answer. Nothing was changed. Please try again."),
				new HttpHeaders(), HttpStatus.BAD_GATEWAY, request);
	}

	/** Left to Spring Security, which answers 401 or 403. */
	@ExceptionHandler
	void accessDenied(AccessDeniedException e) {
		throw e;
	}

	@ExceptionHandler
	ResponseEntity<Object> unexpected(Exception e, WebRequest request) {
		return handleExceptionInternal(e, null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		Map<String, String> fields = new LinkedHashMap<>();
		for (FieldError error : e.getBindingResult().getFieldErrors()) {
			fields.putIfAbsent(error.getField(), error.getDefaultMessage());
		}
		return handleExceptionInternal(e, ApiError.validationFailed(fields), headers, status, request);
	}

	/** Spring uses this one instead when a method also has rules on a parameter or header. */
	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException e,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		if (e.isForReturnValue()) {
			return handleExceptionInternal(e, null, headers, status, request);
		}
		Map<String, String> fields = new LinkedHashMap<>();
		for (ParameterValidationResult result : e.getParameterValidationResults()) {
			for (MessageSourceResolvable error : result.getResolvableErrors()) {
				String name = error instanceof FieldError field ? field.getField()
						: result.getMethodParameter().getParameterName();
				fields.putIfAbsent(name, error.getDefaultMessage());
			}
		}
		return handleExceptionInternal(e, ApiError.validationFailed(fields), headers, status, request);
	}

	@Override
	protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException e,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		// The JSON is fine, but one value is not, for example a date that does not exist.
		if (e.getCause() instanceof InvalidFormatException wrong && !wrong.getPath().isEmpty()) {
			String field = wrong.getPath().getFirst().getPropertyName();
			return handleExceptionInternal(e, ApiError.validationFailed(Map.of(field, "This value is not valid.")),
					headers, status, request);
		}
		return handleExceptionInternal(e,
				ApiError.of("BAD_REQUEST", "The request body is missing or is not the JSON we expected."), headers,
				status, request);
	}

	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		if (status.is5xxServerError()) {
			log.error("Unexpected error", e);
		}
		// The parent class sometimes passes its own kind of body.
		ApiError error = body instanceof ApiError ours ? ours : ApiError.forStatus(status);
		return super.handleExceptionInternal(e, error, headers, status, request);
	}

	/** Always JSON, even when the caller asked for something else. */
	@Override
	protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
			WebRequest request) {
		return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_JSON).body(body);
	}

}
