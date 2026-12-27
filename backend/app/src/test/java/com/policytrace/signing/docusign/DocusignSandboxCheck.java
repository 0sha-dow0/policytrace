package com.policytrace.signing.docusign;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.policytrace.AppProperties;
import com.policytrace.payment.stripe.RecordingLog;
import com.policytrace.signing.SigningGateway;
import com.policytrace.signing.SigningGateway.Signer;
import com.policytrace.signing.SigningGateway.State;

/**
 * Talks to the real DocuSign sandbox. Its name does not end in Test, so the normal build never runs it. To run
 * it, put the four DOCUSIGN_ settings in the environment and call, in backend/:
 *
 * <pre>./mvnw -pl app -am test -Dtest=DocusignSandboxCheck -Dsurefire.failIfNoSpecifiedTests=false</pre>
 *
 * The parts that need a person run only when SANDBOX_LINK_FILE names a file. They write a signing link there and
 * wait. The first link must be signed and the second one declined.
 */
@EnabledIfEnvironmentVariable(named = "DOCUSIGN_PRIVATE_KEY_BASE64", matches = ".+")
class DocusignSandboxCheck {

	static final Signer SIGNER = new Signer("Maple Tester", "owner@maplestreet.example");

	static final String RETURN_URL = "https://policytrace.example/documents/1/signed";

	static final String PAGE = """
			<!DOCTYPE html>
			<html><head><meta charset="utf-8"><title>Policy</title></head>
			<body style="font-family: Helvetica, Arial, sans-serif">
			<h1>General liability policy GL-100001</h1>
			<p>Fictional. Made for a sandbox test. Customer: Café Maple &amp; Söhne</p>
			<p>$500,000.00 / 1,000 x $14.60 x 1.0 = $7,300.00</p>
			<p style="margin-top: 60px">Signature: <span style="color: #ffffff">/sign-here/</span></p>
			</body></html>
			""";

	final RecordingLog log = new RecordingLog();

	final SigningGateway gateway = new DocusignGateway(new AppProperties(null, true, null, null,
			new AppProperties.Docusign(System.getenv("DOCUSIGN_INTEGRATION_KEY"), System.getenv("DOCUSIGN_USER_ID"),
					System.getenv("DOCUSIGN_ACCOUNT_ID"), System.getenv("DOCUSIGN_PRIVATE_KEY_BASE64"))),
			log);

	@AfterEach
	void showTheLog() {
		log.entries().forEach(System.out::println);
	}

	@Test
	void sendsLinksChecksAndCancels() {
		String envelopeId = gateway.send("Policy GL-100001 (test)", PAGE, SIGNER);
		assertThat(gateway.signingUrl(envelopeId, SIGNER, RETURN_URL)).startsWith("https://");
		assertThat(gateway.check(envelopeId)).isEqualTo(new State(State.Status.WAITING, null));

		gateway.cancel(envelopeId, "Sandbox test");
		assertThat(gateway.check(envelopeId)).isEqualTo(new State(State.Status.CANCELLED, null));
		gateway.cancel(envelopeId, "Cancelling twice");
	}

	@Test
	void anEnvelopeThatDoesNotExistCountsAsCancelled() {
		String madeUp = UUID.randomUUID().toString();

		assertThat(gateway.check(madeUp)).isEqualTo(new State(State.Status.CANCELLED, null));
		gateway.cancel(madeUp, "Nothing to cancel");
	}

	@Test
	@EnabledIfEnvironmentVariable(named = "SANDBOX_LINK_FILE", matches = ".+")
	void aPersonSignsAndAnotherOneDeclines() throws Exception {
		Instant start = Instant.now();
		State signed = afterThePerson(1);
		assertThat(signed.status()).isEqualTo(State.Status.SIGNED);
		assertThat(signed.signedAt()).isBetween(start, Instant.now().plusSeconds(60));

		assertThat(afterThePerson(2)).isEqualTo(new State(State.Status.DECLINED, null));
	}

	private State afterThePerson(int number) throws Exception {
		String envelopeId = gateway.send("Policy GL-100001 (test " + number + ")", PAGE, SIGNER);
		Files.writeString(Path.of(System.getenv("SANDBOX_LINK_FILE") + number),
				gateway.signingUrl(envelopeId, SIGNER, RETURN_URL));
		State state = gateway.check(envelopeId);
		for (Instant end = Instant.now().plus(Duration.ofMinutes(9)); state.status() == State.Status.WAITING
				&& Instant.now().isBefore(end); state = gateway.check(envelopeId)) {
			Thread.sleep(5000);
		}
		gateway.cancel(envelopeId, "Nothing left to cancel");
		return state;
	}

}
