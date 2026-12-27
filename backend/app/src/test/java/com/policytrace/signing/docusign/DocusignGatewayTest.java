package com.policytrace.signing.docusign;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.payment.stripe.LocalServer;
import com.policytrace.payment.stripe.LocalServer.Answer;
import com.policytrace.payment.stripe.LocalServer.Request;
import com.policytrace.payment.stripe.RecordingLog;
import com.policytrace.signing.SigningGateway;
import com.policytrace.signing.SigningGateway.Signer;
import com.policytrace.signing.SigningGateway.State;

/** The real gateway, with a key made for this test, talking to a server on this machine. */
class DocusignGatewayTest {

	static final String ENVELOPES = "/restapi/v2.1/accounts/account-1/envelopes";

	static final Signer SIGNER = new Signer("Maple Street Diner", "owner@maplestreet.example");

	static final String WAITING = "{\"envelopeId\":\"env-1\",\"status\":\"sent\"}";

	static final Answer CANNOT_CANCEL = new Answer(400,
			"{\"errorCode\":\"ENVELOPE_CANNOT_VOID_INVALID_STATE\",\"message\":\"owner@maplestreet.example\"}");

	static final String UNKNOWN_ENVELOPE = "{\"errorCode\":\"ENVELOPE_DOES_NOT_EXIST\",\"message\":\"x\"}";

	static KeyPair keys;

	final LocalServer docusign = new LocalServer();

	final RecordingLog log = new RecordingLog();

	/** What the server answers after the login. */
	Function<Request, Answer> api = request -> new Answer(404, "{}");

	int tokenSeconds = 3600;

	String accountAddress = docusign.address();

	SigningGateway gateway = gateway(keyFile());

	@BeforeAll
	static void makeKeys() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		keys = generator.generateKeyPair();
	}

	@BeforeEach
	void answerLikeDocusign() {
		docusign.answer(request -> switch (request.path()) {
			case "/oauth/token" -> new Answer(200, "{\"access_token\":\"token-" + count("/oauth/token")
					+ "-do-not-print-me\",\"token_type\":\"Bearer\",\"expires_in\":" + tokenSeconds + "}");
			case "/oauth/userinfo" -> new Answer(200, """
					{"sub":"user-1","accounts":[{"account_id":"other","base_uri":"https://demo.docusign.net"},
					 {"account_id":"ACCOUNT-1","base_uri":"%s"}]}""".formatted(accountAddress));
			default -> api.apply(request);
		});
	}

	@AfterEach
	void nothingSecretWasLogged() {
		docusign.close();
		assertThat(log.entries()).allSatisfy(entry -> {
			assertThat(entry.service()).isEqualTo(IntegrationLog.DOCUSIGN);
			assertThat(entry.summary()).isNotBlank().doesNotContain("do-not-print-me", "@", "account-1");
		});
	}

	@Test
	void logsInWithANoteSignedByOurKey() throws Exception {
		api = request -> new Answer(200, WAITING);

		gateway.check("env-1");

		Request login = docusign.requests().getFirst();
		assertThat(login.fields()).containsEntry("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer");
		String[] note = login.fields().get("assertion").split("\\.");
		assertThat(json(note[0]).path("alg").asString()).isEqualTo("RS256");
		JsonNode claims = json(note[1]);
		assertThat(claims.path("iss").asString()).isEqualTo("integration-key");
		assertThat(claims.path("sub").asString()).isEqualTo("user-1");
		assertThat(claims.path("aud").asString()).isEqualTo("account-d.docusign.com");
		assertThat(claims.path("scope").asString()).isEqualTo("signature impersonation");
		assertThat(claims.path("exp").asLong() - claims.path("iat").asLong()).isEqualTo(3600);
		Signature signature = Signature.getInstance("SHA256withRSA");
		signature.initVerify(keys.getPublic());
		signature.update((note[0] + "." + note[1]).getBytes(StandardCharsets.US_ASCII));
		assertThat(signature.verify(Base64.getUrlDecoder().decode(note[2]))).isTrue();
	}

	@Test
	void sendsOnePageForSigningWithoutAnEmail() {
		api = request -> new Answer(201, WAITING);

		assertThat(gateway.send("Policy GL-100001", "<p>Café</p>/sign-here/", SIGNER)).isEqualTo("env-1");

		Request sent = docusign.requests().getLast();
		assertThat(sent.method() + " " + sent.path()).isEqualTo("POST " + ENVELOPES);
		assertThat(sent.header("Authorization")).isEqualTo("Bearer token-1-do-not-print-me");
		JsonNode envelope = JsonMapper.shared().readTree(sent.body());
		assertThat(envelope.path("status").asString()).isEqualTo("sent");
		assertThat(envelope.path("emailSubject").asString()).isEqualTo("Policy GL-100001");
		JsonNode document = envelope.path("documents").path(0);
		assertThat(document.path("fileExtension").asString()).isEqualTo("html");
		byte[] html = Base64.getDecoder().decode(document.path("documentBase64").asString());
		assertThat(new String(html, StandardCharsets.UTF_8)).isEqualTo("<p>Café</p>/sign-here/");
		JsonNode signer = envelope.path("recipients").path("signers").path(0);
		assertThat(signer.path("clientUserId").asString()).as("tells DocuSign to send no email").isNotBlank();
		assertThat(signer.path("name").asString()).isEqualTo("Maple Street Diner");
		assertThat(signer.path("email").asString()).isEqualTo("owner@maplestreet.example");
		assertThat(signer.at("/tabs/signHereTabs/0/anchorString").asString()).isEqualTo("/sign-here/");
		assertThat(signer.at("/tabs/dateSignedTabs/0/anchorString").asString()).isEqualTo("/sign-here/");
		assertThat(log.last()).isEqualTo(new RecordingLog.Entry("service:docusign", "Send for signing", "env-1", true,
				"Sent \"Policy GL-100001\" for signing."));
	}

	@Test
	void theLinkIsForTheSameSigner() {
		api = request -> new Answer(201, request.path().endsWith("/views/recipient")
				? "{\"url\":\"https://sign.example/once\"}" : WAITING);
		gateway.send("Policy GL-100001", "/sign-here/", SIGNER);
		JsonNode sent = JsonMapper.shared().readTree(docusign.requests().getLast().body());

		String url = gateway.signingUrl("env-1", SIGNER, "http://localhost:5173/documents/1/signed");

		assertThat(url).isEqualTo("https://sign.example/once");
		assertThat(docusign.requests().getLast().path()).isEqualTo(ENVELOPES + "/env-1/views/recipient");
		JsonNode view = JsonMapper.shared().readTree(docusign.requests().getLast().body());
		assertThat(view.path("clientUserId")).isEqualTo(sent.at("/recipients/signers/0/clientUserId"));
		assertThat(view.path("userName").asString()).isEqualTo("Maple Street Diner");
		assertThat(view.path("email").asString()).isEqualTo("owner@maplestreet.example");
		assertThat(view.path("returnUrl").asString()).isEqualTo("http://localhost:5173/documents/1/signed");
	}

	@ParameterizedTest
	@CsvSource({ "sent, WAITING", "delivered, WAITING", "declined, DECLINED", "voided, CANCELLED" })
	void readsTheRealState(String docusignStatus, State.Status status) {
		api = request -> new Answer(200, "{\"status\":\"" + docusignStatus + "\"}");

		assertThat(gateway.check("env-1")).isEqualTo(new State(status, null));
	}

	@Test
	void aSignedDocumentHasItsTime() {
		api = request -> new Answer(200,
				"{\"status\":\"completed\",\"completedDateTime\":\"2026-12-26T18:00:00.1230000Z\"}");

		assertThat(gateway.check("env-1"))
			.isEqualTo(new State(State.Status.SIGNED, Instant.parse("2026-12-26T18:00:00.123Z")));
	}

	@Test
	void cancelsWithAReasonThatIsNotTooLong() {
		api = request -> new Answer(200, "{\"envelopeId\":\"env-1\"}");

		gateway.cancel("env-1", "x".repeat(300));

		Request sent = docusign.requests().getLast();
		assertThat(sent.method() + " " + sent.path()).isEqualTo("PUT " + ENVELOPES + "/env-1");
		JsonNode body = JsonMapper.shared().readTree(sent.body());
		assertThat(body.path("status").asString()).isEqualTo("voided");
		assertThat(body.path("voidedReason").asString()).hasSize(200);
	}

	@ParameterizedTest
	@ValueSource(strings = { "completed\",\"completedDateTime\":\"2026-12-26T18:00:00Z", "declined", "voided" })
	void cancellingAFinishedDocumentIsFine(String status) {
		api = request -> request.method().equals("PUT") ? CANNOT_CANCEL
				: new Answer(200, "{\"status\":\"" + status + "\"}");

		gateway.cancel("env-1", "Withdrawn");
	}

	@Test
	void aRefusedCancelOfAWaitingDocumentIsAFailure() {
		api = request -> request.method().equals("PUT") ? CANNOT_CANCEL : new Answer(200, WAITING);

		assertUnavailable(() -> gateway.cancel("env-1", "Withdrawn"));

		assertThat(log.last().summary())
			.isEqualTo("DocuSign answered with an error: status 400, code ENVELOPE_CANNOT_VOID_INVALID_STATE.");
	}

	@Test
	void anEnvelopeThatDocusignDoesNotHaveCountsAsCancelled() {
		api = request -> new Answer(404, UNKNOWN_ENVELOPE);

		assertThat(gateway.check("env-1")).isEqualTo(new State(State.Status.CANCELLED, null));

		assertThat(log.last()).isEqualTo(new RecordingLog.Entry("service:docusign", "Check signature", "env-1", true,
				"DocuSign does not have the document any more."));
	}

	@Test
	void cancellingAnEnvelopeThatDocusignDoesNotHaveIsFine() {
		api = request -> new Answer(404, UNKNOWN_ENVELOPE);

		gateway.cancel("env-1", "Withdrawn");
	}

	/** Otherwise a mistake on our side could make a signed document look unsigned. */
	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "404 | {}", "404 | ''", "404 | <html>Not found</html>",
					"404 | {\"errorCode\":\"RESOURCE_NOT_FOUND\",\"message\":\"ENVELOPE_DOES_NOT_EXIST\"}",
					"400 | {\"errorCode\":\"USER_DOES_NOT_BELONG_TO_SPECIFIED_ACCOUNT\"}",
					"401 | {\"errorCode\":\"USER_LACKS_MEMBERSHIP\"}",
					"401 | {\"errorCode\":\"AUTHORIZATION_INVALID_TOKEN\"}", "403 | {}",
					"500 | {\"errorCode\":\"ENVELOPE_DOES_NOT_EXIST\"}" })
	void anyOtherErrorSaysNothingAboutTheDocument(int status, String body) {
		api = request -> new Answer(status, body);

		assertUnavailable(() -> gateway.check("env-1"));
		assertUnavailable(() -> gateway.cancel("env-1", "Withdrawn"));
	}

	@Test
	void keepsTheTokenForLaterRequests() {
		api = request -> new Answer(200, WAITING);

		gateway.check("env-1");
		gateway.check("env-1");

		assertThat(count("/oauth/token")).isEqualTo(1);
		assertThat(count("/oauth/userinfo")).isEqualTo(1);
	}

	@Test
	void getsANewTokenShortlyBeforeTheOldOneEnds() {
		tokenSeconds = 299;
		api = request -> new Answer(200, WAITING);

		gateway.check("env-1");
		gateway.check("env-1");

		assertThat(docusign.requests().getLast().header("Authorization")).isEqualTo("Bearer token-2-do-not-print-me");
	}

	@Test
	void logsInAgainWhenDocusignEndsATokenEarly() {
		api = request -> request.header("Authorization").contains("token-1") ? new Answer(401, "{}")
				: new Answer(200, WAITING);

		assertUnavailable(() -> gateway.check("env-1"));
		assertThat(gateway.check("env-1").status()).isEqualTo(State.Status.WAITING);
	}

	@Test
	void manyRequestsAtOnceLeadToOneLogin() throws Exception {
		api = request -> new Answer(200, WAITING);
		try (ExecutorService threads = Executors.newFixedThreadPool(20)) {
			List<Callable<State>> checks = Collections.nCopies(20, () -> gateway.check("env-1"));

			for (var check : threads.invokeAll(checks)) {
				assertThat(check.get().status()).isEqualTo(State.Status.WAITING);
			}
		}
		assertThat(count("/oauth/token")).isEqualTo(1);
	}

	@Test
	void refusesAProductionAccount() {
		accountAddress = "https://na3.docusign.net";
		api = request -> new Answer(200, WAITING);

		assertUnavailable(() -> gateway.check("env-1"));

		assertThat(log.last().summary()).isEqualTo("The account is not in the DocuSign sandbox.");
		assertThat(docusign.requests()).extracting(Request::path).containsExactly("/oauth/token", "/oauth/userinfo");
	}

	@Test
	void neverAsksAboutADocumentInAnAccountThatIsNotOurs() {
		docusign.answer(request -> switch (request.path()) {
			case "/oauth/token" -> new Answer(200, "{\"access_token\":\"t\",\"expires_in\":3600}");
			case "/oauth/userinfo" -> new Answer(200,
					"{\"accounts\":[{\"account_id\":\"other\",\"base_uri\":\"" + docusign.address() + "\"}]}");
			default -> new Answer(404, UNKNOWN_ENVELOPE);
		});

		assertUnavailable(() -> gateway.check("env-1"));

		assertThat(log.last().summary()).isEqualTo("The user has no account with the id in DOCUSIGN_ACCOUNT_ID.");
		assertThat(docusign.requests()).extracting(Request::path).containsExactly("/oauth/token", "/oauth/userinfo");
	}

	@Test
	void saysWhyALoginWasRefused() {
		docusign.answer(400, "{\"error\":\"consent_required\"}");

		assertUnavailable(() -> gateway.check("env-1"));

		assertThat(log.last().summary())
			.isEqualTo("DocuSign answered with an error: status 400, code consent_required.");
	}

	@ParameterizedTest
	@ValueSource(strings = { "do-not-print-me", "ZG8tbm90LXByaW50LW1l", "" })
	void aBrokenKeyIsReportedWithoutPrintingIt(String key) {
		gateway = gateway(key);

		assertUnavailable(() -> gateway.check("env-1"));

		assertThat(log.last().summary()).startsWith("DOCUSIGN_PRIVATE_KEY_BASE64 is not");
		assertThat(docusign.requests()).isEmpty();
	}

	@Test
	void keepsDocusignsOwnWordsOutOfTheError() {
		api = request -> new Answer(500, "{\"errorCode\":\"X\",\"message\":\"do-not-print-me account-1 a@b.example\"}");

		assertUnavailable(() -> gateway.signingUrl("env-1", SIGNER, "http://localhost:5173"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "{}", "<html>Maintenance</html>" })
	void anAnswerWeCannotReadIsAFailure(String body) {
		api = request -> new Answer(200, body);

		assertUnavailable(() -> gateway.check("env-1"));
	}

	@Test
	void doesNotWaitLongForAnAnswer() {
		docusign.hang();
		Instant start = Instant.now();

		assertUnavailable(() -> gateway.check("env-1"));

		assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(5));
		assertThat(log.last().summary()).isEqualTo("DocuSign did not answer.");
	}

	private long count(String path) {
		return docusign.requests().stream().filter(request -> request.path().equals(path)).count();
	}

	private SigningGateway gateway(String key) {
		return new DocusignGateway(new AppProperties.Docusign("integration-key", "user-1", "account-1", key), log,
				docusign.address(), docusign.address(), Duration.ofMillis(300));
	}

	/** The way DocuSign hands it out: the bare RSA key. Java puts 26 bytes in front of it, for 2048 bits. */
	private static String keyFile() {
		byte[] wrapped = keys.getPrivate().getEncoded();
		byte[] bare = Arrays.copyOfRange(wrapped, 26, wrapped.length);
		String pem = "-----BEGIN RSA PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, new byte[] { '\n' })
			.encodeToString(bare) + "\n-----END RSA PRIVATE KEY-----\n";
		return Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.US_ASCII));
	}

	private void assertUnavailable(ThrowingCallable call) {
		assertThatExceptionOfType(ServiceUnavailableException.class).isThrownBy(call).satisfies(e -> {
			assertThat(e.service()).isEqualTo(IntegrationLog.DOCUSIGN);
			assertThat(Throwables.getStackTrace(e)).doesNotContain("do-not-print-me", "@", "account-1");
		});
		assertThat(log.last().ok()).isFalse();
	}

	private static JsonNode json(String part) {
		return JsonMapper.shared().readTree(Base64.getUrlDecoder().decode(part));
	}

}
