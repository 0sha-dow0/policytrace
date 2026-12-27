package com.policytrace.signing.docusign;

import static com.policytrace.integrationlog.IntegrationLog.DOCUSIGN;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.signing.docusign.DocusignAnswers.Problem;

/**
 * Logs the app in to DocuSign without a password (JWT login): we sign a short note with our private key, and
 * DocuSign gives an access token for it that works for an hour.
 */
class DocusignLogin {

	private static final String LOG_IN = "Log in";

	/** DocuSign checks that the note is meant for its sandbox. */
	private static final String SANDBOX = "account-d.docusign.com";

	private static final Duration RENEW_EARLY = Duration.ofMinutes(5);

	private final AppProperties.Docusign settings;

	private final RestClient http;

	private final String loginAddress;

	private final String apiAddress;

	private final IntegrationLog log;

	private String token;

	private Instant renewAt = Instant.MIN;

	/** @param apiAddress the only address our account may live at */
	DocusignLogin(AppProperties.Docusign settings, RestClient http, String loginAddress, String apiAddress,
			IntegrationLog log) {
		this.settings = settings;
		this.http = http;
		this.loginAddress = loginAddress;
		this.apiAddress = apiAddress;
		this.log = log;
	}

	/** One thread at a time, so that several requests at once lead to one login. */
	synchronized String token() {
		if (!Instant.now().isBefore(renewAt)) {
			try {
				JsonNode answer = askForToken();
				String newToken = DocusignAnswers.text(answer, "access_token");
				checkAccount(newToken);
				token = newToken;
				renewAt = Instant.now().plusSeconds(answer.path("expires_in").asLong(0)).minus(RENEW_EARLY);
			}
			catch (RestClientException e) {
				throw DocusignAnswers.failed(log, LOG_IN, null, e);
			}
			log.sent(DOCUSIGN, LOG_IN, null, true, "Logged in to the sandbox.");
		}
		return token;
	}

	/** DocuSign no longer accepts the token, so the next request logs in again. */
	synchronized void forget() {
		renewAt = Instant.MIN;
	}

	private JsonNode askForToken() {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer");
		form.add("assertion", signedNote());
		return http.post()
			.uri(loginAddress + "/oauth/token")
			.contentType(MediaType.APPLICATION_FORM_URLENCODED)
			.body(form)
			.retrieve()
			.body(JsonNode.class);
	}

	/** A production account lives at another address, and is refused here. */
	private void checkAccount(String newToken) {
		JsonNode user = http.get()
			.uri(loginAddress + "/oauth/userinfo")
			.headers(headers -> headers.setBearerAuth(newToken))
			.retrieve()
			.body(JsonNode.class);
		for (JsonNode account : user.path("accounts")) {
			if (settings.accountId().equalsIgnoreCase(account.path("account_id").asString(""))) {
				if (apiAddress.equals(account.path("base_uri").asString(""))) {
					return;
				}
				throw new Problem("The account is not in the DocuSign sandbox.");
			}
		}
		throw new Problem("The user has no account with the id in DOCUSIGN_ACCOUNT_ID.");
	}

	private String signedNote() {
		long now = Instant.now().getEpochSecond();
		String note = encoded(Map.of("alg", "RS256", "typ", "JWT")) + "."
				+ encoded(Map.of("iss", settings.integrationKey(), "sub", settings.userId(), "aud", SANDBOX, "iat",
						now, "exp", now + 3600, "scope", "signature impersonation"));
		try {
			Signature signature = Signature.getInstance("SHA256withRSA");
			signature.initSign(PrivateKeys.read(settings.privateKeyBase64()));
			signature.update(note.getBytes(StandardCharsets.US_ASCII));
			return note + "." + encoded(signature.sign());
		}
		catch (IllegalArgumentException | GeneralSecurityException e) {
			// The exception could repeat a part of the key, so it goes no further.
			throw new Problem("DOCUSIGN_PRIVATE_KEY_BASE64 is not a DocuSign key file in base64.");
		}
	}

	private static String encoded(Map<String, ?> json) {
		return encoded(JsonMapper.shared().writeValueAsBytes(json));
	}

	private static String encoded(byte[] bytes) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

}
