package com.policytrace.integrationlog;

/** Stripe or DocuSign did not answer, or refused what we asked. Nothing was changed on our side. */
public class ServiceUnavailableException extends RuntimeException {

	private final String service;

	public ServiceUnavailableException(String service, String message, Throwable cause) {
		super(message, cause);
		this.service = service;
	}

	/** For example service:stripe. */
	public String service() {
		return service;
	}

}
