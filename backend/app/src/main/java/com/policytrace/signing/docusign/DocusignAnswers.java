package com.policytrace.signing.docusign;

import static com.policytrace.integrationlog.IntegrationLog.DOCUSIGN;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;

/** Reads what DocuSign answers, and turns every failure into the one exception that the app knows. */
final class DocusignAnswers {

	/** For example ENVELOPE_CANNOT_VOID_INVALID_STATE, or consent_required while logging in. */
	private static final Pattern ERROR_CODE = Pattern.compile("\"(?:errorCode|error)\"\\s*:\\s*\"(\\w+)\"");

	private static final String UNKNOWN_ENVELOPE = "ENVELOPE_DOES_NOT_EXIST";

	private DocusignAnswers() {
	}

	static String text(JsonNode answer, String field) {
		String text = answer == null ? "" : answer.path(field).asString("");
		if (text.isEmpty()) {
			throw new Problem("The answer has no " + field + ".");
		}
		return text;
	}

	/** Only this one error code says so. A bare "not found" can also be a mistake on our side. */
	static boolean saysUnknownEnvelope(RestClientException e) {
		return e instanceof HttpClientErrorException refused && errorCode(refused).equals(UNKNOWN_ENVELOPE);
	}

	/** Leaves out DocuSign's own words, because they can repeat what we sent, such as an email. */
	static ServiceUnavailableException failed(IntegrationLog log, String action, String envelopeId,
			RestClientException e) {
		String problem = switch (e) {
			case ResourceAccessException noAnswer -> "DocuSign did not answer.";
			case RestClientResponseException refused -> "DocuSign answered with an error: status %d, code %s."
				.formatted(refused.getStatusCode().value(), errorCode(refused));
			case Problem ours -> ours.getMessage();
			default -> "DocuSign gave an answer that we cannot read.";
		};
		log.sent(DOCUSIGN, action, envelopeId, false, problem);
		// Only the network error below it is safe to pass on. The others hold addresses or whole answers.
		Throwable cause = e instanceof ResourceAccessException ? e.getCause() : null;
		return new ServiceUnavailableException(DOCUSIGN, action + ": " + problem, cause);
	}

	private static String errorCode(RestClientResponseException refused) {
		Matcher code = ERROR_CODE.matcher(refused.getResponseBodyAsString());
		return code.find() ? code.group(1) : "none";
	}

	/** Something we noticed ourselves. Its message is always safe to log. */
	static class Problem extends RestClientException {

		Problem(String message) {
			super(message);
		}

	}

}
