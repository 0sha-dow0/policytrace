package com.policytrace.signing.docusign;

import static com.policytrace.integrationlog.IntegrationLog.DOCUSIGN;
import static com.policytrace.signing.docusign.DocusignAnswers.text;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.signing.SigningGateway;

/**
 * Gets documents signed in the DocuSign sandbox. The signer goes there straight from our app, so DocuSign
 * sends them no email. No other package knows DocuSign.
 */
@Component
class DocusignGateway implements SigningGateway {

	/** Fixed, so that a production account can never be used. */
	private static final String LOGIN_ADDRESS = "https://account-d.docusign.com";

	private static final String API_ADDRESS = "https://demo.docusign.net";

	private static final String SEND = "Send for signing";

	private static final String LINK = "Get signing link";

	private static final String CHECK = "Check signature";

	private static final String CANCEL = "Cancel signing";

	/** Any fixed text. Having one tells DocuSign that the signer comes from our app and not from an email. */
	private static final String SIGNER_ID = "policyholder";

	private final RestClient http;

	private final DocusignLogin login;

	private final String envelopes;

	private final IntegrationLog log;

	@Autowired
	DocusignGateway(AppProperties app, IntegrationLog log) {
		this(app.docusign(), log, LOGIN_ADDRESS, API_ADDRESS, Duration.ofSeconds(8));
	}

	DocusignGateway(AppProperties.Docusign settings, IntegrationLog log, String loginAddress, String apiAddress,
			Duration readTimeout) {
		// The server has few threads, so none of them waits long.
		JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
		requests.setReadTimeout(readTimeout);
		this.http = RestClient.builder().requestFactory(requests).build();
		this.login = new DocusignLogin(settings, http, loginAddress, apiAddress, log);
		this.envelopes = apiAddress + "/restapi/v2.1/accounts/" + settings.accountId() + "/envelopes";
		this.log = log;
	}

	@Override
	public String send(String title, String html, Signer signer) {
		Map<String, Object> document = Map.of("documentId", "1", "name", title, "fileExtension", "html",
				"documentBase64", Base64.getEncoder().encodeToString(html.getBytes(StandardCharsets.UTF_8)));
		Map<String, Object> fields = Map.of(
				"signHereTabs", List.of(Map.of("anchorString", SIGN_HERE)),
				"dateSignedTabs", List.of(Map.of("anchorString", SIGN_HERE, "anchorUnits", "pixels",
						"anchorXOffset", "200")));
		Map<String, Object> recipient = Map.of("recipientId", "1", "clientUserId", SIGNER_ID, "name", signer.name(),
				"email", signer.email(), "tabs", fields);
		Map<String, Object> envelope = Map.of("emailSubject", atMost(100, title), "documents", List.of(document),
				"recipients", Map.of("signers", List.of(recipient)), "status", "sent");
		try {
			String envelopeId = text(ask(HttpMethod.POST, "", envelope), "envelopeId");
			log.sent(DOCUSIGN, SEND, envelopeId, true, "Sent \"" + title + "\" for signing.");
			return envelopeId;
		}
		catch (RestClientException e) {
			throw DocusignAnswers.failed(log, SEND, null, e);
		}
	}

	@Override
	public String signingUrl(String envelopeId, Signer signer, String returnUrl) {
		// The signer is already logged in to our app, so DocuSign does not check who they are again.
		Map<String, Object> view = Map.of("clientUserId", SIGNER_ID, "userName", signer.name(), "email",
				signer.email(), "authenticationMethod", "none", "returnUrl", returnUrl);
		try {
			String url = text(ask(HttpMethod.POST, "/" + envelopeId + "/views/recipient", view), "url");
			log.sent(DOCUSIGN, LINK, envelopeId, true, "Got a link that works once.");
			return url;
		}
		catch (RestClientException e) {
			throw DocusignAnswers.failed(log, LINK, envelopeId, e);
		}
	}

	@Override
	public State check(String envelopeId) {
		try {
			JsonNode envelope = ask(HttpMethod.GET, "/" + envelopeId, null);
			String status = text(envelope, "status");
			State state = switch (status) {
				case "completed" -> new State(State.Status.SIGNED,
						Instant.parse(text(envelope, "completedDateTime")));
				case "declined" -> new State(State.Status.DECLINED, null);
				case "voided" -> new State(State.Status.CANCELLED, null);
				default -> new State(State.Status.WAITING, null);
			};
			log.sent(DOCUSIGN, CHECK, envelopeId, true, "DocuSign says the document is " + status + ".");
			return state;
		}
		catch (RestClientException e) {
			if (DocusignAnswers.saysUnknownEnvelope(e)) {
				// The sandbox deletes documents after 30 days. The customer needs a new one.
				log.sent(DOCUSIGN, CHECK, envelopeId, true, "DocuSign does not have the document any more.");
				return new State(State.Status.CANCELLED, null);
			}
			throw DocusignAnswers.failed(log, CHECK, envelopeId, e);
		}
	}

	@Override
	public void cancel(String envelopeId, String reason) {
		try {
			ask(HttpMethod.PUT, "/" + envelopeId, Map.of("status", "voided", "voidedReason", atMost(200, reason)));
			log.sent(DOCUSIGN, CANCEL, envelopeId, true, "Cancelled the document.");
		}
		catch (HttpClientErrorException e) {
			// DocuSign cancels only documents that are still waiting. Any other one needs no cancelling.
			log.sent(DOCUSIGN, CANCEL, envelopeId, false, "DocuSign refused, so we ask for the real state.");
			if (check(envelopeId).status() == State.Status.WAITING) {
				throw DocusignAnswers.failed(log, CANCEL, envelopeId, e);
			}
		}
		catch (RestClientException e) {
			throw DocusignAnswers.failed(log, CANCEL, envelopeId, e);
		}
	}

	private JsonNode ask(HttpMethod method, String path, Map<String, Object> body) {
		RestClient.RequestBodySpec request = http.method(method)
			.uri(envelopes + path)
			.headers(headers -> headers.setBearerAuth(login.token()));
		if (body != null) {
			request.contentType(MediaType.APPLICATION_JSON).body(body);
		}
		try {
			return request.retrieve().body(JsonNode.class);
		}
		catch (HttpClientErrorException.Unauthorized e) {
			login.forget();
			throw e;
		}
	}

	private static String atMost(int length, String text) {
		return text.length() <= length ? text : text.substring(0, length);
	}

}
