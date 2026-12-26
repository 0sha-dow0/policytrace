package com.policytrace.payment.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import com.stripe.Stripe;
import com.stripe.StripeClient;
import com.stripe.model.Event;
import com.stripe.net.Webhook;
import com.stripe.param.EventListParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.payment.PaymentGateway.Message;
import com.policytrace.payment.PaymentGateway.Page;
import com.policytrace.payment.PaymentGateway.PageRequest;
import com.policytrace.payment.PaymentGateway.PageState;

/**
 * Talks to the real Stripe sandbox. Its name does not end in Test, so the normal build never runs it. To run it,
 * put STRIPE_SECRET_KEY in the environment and call, in backend/:
 *
 * <pre>./mvnw -pl app -am test -Dtest=StripeSandboxCheck -Dsurefire.failIfNoSpecifiedTests=false</pre>
 *
 * The part that needs a person runs only when SANDBOX_LINK_FILE names a file. It writes the address of a page
 * there, and waits until someone has a card declined and then pays with 4242 4242 4242 4242.
 */
@EnabledIfEnvironmentVariable(named = "STRIPE_SECRET_KEY", matches = "(sk|rk)_test_.+")
class StripeSandboxCheck {

	static final String APP_URL = "https://policytrace.example";

	/** Made up. The messages are signed here, with Stripe's real content. */
	static final String WEBHOOK_SECRET = "whsec_made_up";

	final String key = System.getenv("STRIPE_SECRET_KEY");

	/** Never used before, so Stripe does not find an older page for it. */
	final long paymentId = System.currentTimeMillis();

	final RecordingLog log = new RecordingLog();

	final StripeGateway gateway = new StripeGateway(
			new AppProperties(APP_URL, true, null, new AppProperties.Stripe(key, WEBHOOK_SECRET), null), log,
			Stripe.LIVE_API_BASE, 5000);

	@AfterEach
	void showTheLog() {
		log.entries().forEach(System.out::println);
	}

	@Test
	void opensAndClosesAPage() {
		Page page = gateway.open(request("3650.00"));
		assertThat(gateway.open(request("3650.00"))).as("asking twice").isEqualTo(page);
		assertThat(gateway.check(page.sessionId()))
			.isEqualTo(new PageState(PageState.Status.OPEN, page.url(), null));

		assertThat(gateway.close(page.sessionId()).status()).isEqualTo(PageState.Status.CLOSED);
		assertThat(gateway.check(page.sessionId()).status()).isEqualTo(PageState.Status.CLOSED);
		assertThat(gateway.close(page.sessionId()).status()).as("closing twice").isEqualTo(PageState.Status.CLOSED);
	}

	/** Stripe's own limit. If this ever fails, Stripe changed it. */
	@Test
	void stripeTakesNothingBelowFiftyCents() {
		gateway.close(gateway.open(request("0.50")).sessionId());

		assertThatExceptionOfType(ServiceUnavailableException.class)
			.isThrownBy(() -> gateway.open(new PageRequest(paymentId + 1, Instant.now(), new BigDecimal("0.49"), "Too small",
					"owner@maplestreet.example", APP_URL + "/payments/" + (paymentId + 1))));
	}

	@Test
	@EnabledIfEnvironmentVariable(named = "SANDBOX_LINK_FILE", matches = ".+")
	void aDeclinedCardThenAPaymentThatIsSentBack() throws Exception {
		Page page = gateway.open(request("9125.00"));
		Files.writeString(Path.of(System.getenv("SANDBOX_LINK_FILE")), page.url());

		PageState state = gateway.check(page.sessionId());
		for (Instant end = Instant.now().plus(Duration.ofMinutes(9)); state.status() == PageState.Status.OPEN
				&& Instant.now().isBefore(end); state = gateway.check(page.sessionId())) {
			Thread.sleep(3000);
		}
		assertThat(state.status()).isEqualTo(PageState.Status.PAID);
		assertThat(state.receipt().amount()).isEqualTo(new BigDecimal("9125.00"));
		assertThat(state.receipt().cardLast4()).isEqualTo("4242");
		assertThat(state.receipt().cardFingerprint()).isNotBlank();
		assertThat(gateway.close(page.sessionId())).as("the customer was faster").isEqualTo(state);

		assertThat(message("checkout.session.completed").sessionId()).isEqualTo(page.sessionId());
		Message declined = message("payment_intent.payment_failed");
		assertThat(declined.type()).isEqualTo(Message.Type.CARD_DECLINED);
		System.out.println(declined);

		gateway.sendBack(state.receipt().paymentIntentId());
		gateway.sendBack(state.receipt().paymentIntentId());
	}

	/** The latest real message of this kind about our payment, read the way the app reads it. */
	private Message message(String type) throws Exception {
		StripeClient stripe = new StripeClient(key);
		for (Event event : stripe.v1().events().list(EventListParams.builder().setType(type).build()).getData()) {
			String body = stripe.v1().events().retrieve(event.getId()).getLastResponse().body();
			Message message = gateway.read(body, Webhook.Signature.generateSignatureHeader(body, WEBHOOK_SECRET));
			if (Long.valueOf(paymentId).equals(message.paymentId())) {
				return message;
			}
		}
		throw new AssertionError("Stripe has no " + type + " for this payment.");
	}

	private PageRequest request(String amount) {
		return new PageRequest(paymentId, Instant.ofEpochMilli(paymentId), new BigDecimal(amount), "Policy GL-100001 (test)",
				"owner@maplestreet.example", APP_URL + "/payments/" + paymentId);
	}

}
