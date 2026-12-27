package com.policytrace.payment.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.stripe.Stripe;
import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.Refund;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.EventListParams;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.RefundListParams;
import com.stripe.param.checkout.SessionCreateParams;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.payment.PaymentGateway.Facts;
import com.policytrace.payment.PaymentGateway.Message;
import com.policytrace.payment.PaymentGateway.Page;
import com.policytrace.payment.PaymentGateway.PageRequest;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.payment.PaymentGateway.RefundFacts;
import com.policytrace.payment.PaymentGateway.RefundRequest;
import com.policytrace.payment.PaymentGateway.RefundState;
import com.policytrace.payment.PaymentGateway.TestCard;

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

	@Test
	void clicksAtTheSameMomentGetOnePage() throws Exception {
		List<Page> pages = atTheSameMoment(3, () -> gateway.open(request("3650.00")));

		assertThat(pages).containsOnly(pages.getFirst());
		assertThat(gateway.close(pages.getFirst().sessionId()).status()).isEqualTo(PageState.Status.CLOSED);
	}

	/** Without our waiting. Shows the refusal that the gateway waits for. */
	@Test
	void stripeRefusesAKeyThatIsInUse() throws Exception {
		StripeClient stripe = StripeClient.builder().setApiKey(key).setMaxNetworkRetries(0).build();
		SessionCreateParams page = SessionCreateParams.builder()
			.setMode(SessionCreateParams.Mode.PAYMENT)
			.addAllowedPaymentMethodType(SessionCreateParams.AllowedPaymentMethodType.CARD)
			.setSuccessUrl(APP_URL)
			.addLineItem(SessionCreateParams.LineItem.builder()
				.setQuantity(1L)
				.setPriceData(SessionCreateParams.LineItem.PriceData.builder()
					.setCurrency("usd")
					.setUnitAmount(5000L)
					.setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
						.setName("Same key (test)")
						.build())
					.build())
				.build())
			.build();
		RequestOptions sameKey = RequestOptions.builder().setIdempotencyKey("same key " + paymentId).build();

		List<String> answers = atTheSameMoment(3, () -> {
			try {
				return stripe.v1().checkout().sessions().create(page, sameKey).getId();
			}
			catch (StripeException e) {
				return e.getClass().getSimpleName() + " " + e.getStatusCode() + " " + e.getCode();
			}
		});
		System.out.println(answers);
		for (String id : Set.copyOf(answers)) {
			if (id.startsWith("cs_")) {
				stripe.v1().checkout().sessions().expire(id);
			}
		}
		assertThat(answers).anyMatch(answer -> answer.startsWith("cs_"))
			.anyMatch(answer -> answer.endsWith(" 409 idempotency_key_in_use"));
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

	/**
	 * Pays with a test card without the page, so nobody has to type. A refund can stay PROCESSING, because Stripe
	 * takes it from the money that is already available. It also prints which messages Stripe made about it.
	 */
	@Test
	void partsOfAPaymentGoBackOnceEach() throws Exception {
		StripeClient stripe = new StripeClient(key);
		PaymentIntent paid = stripe.v1()
			.paymentIntents()
			.create(PaymentIntentCreateParams.builder()
				.setAmount(365_000L)
				.setCurrency("usd")
				.setPaymentMethod("pm_card_visa")
				.addAllowedPaymentMethodType(PaymentIntentCreateParams.AllowedPaymentMethodType.CARD)
				.setConfirm(true)
				.setDescription("Policy GL-100001 (test)")
				.build());
		assertThat(paid.getStatus()).isEqualTo("succeeded");
		RefundRequest first = new RefundRequest(paymentId, Instant.ofEpochMilli(paymentId), paid.getId(),
				new BigDecimal("1242.00"));
		// Another part, and as small as an amount can be.
		RefundRequest second = new RefundRequest(paymentId + 1, Instant.ofEpochMilli(paymentId), paid.getId(),
				new BigDecimal("0.01"));

		RefundState answer = gateway.refund(first);
		assertThat(answer.status()).isNotEqualTo(RefundState.Status.FAILED);
		assertThat(gateway.refund(first).refundId()).as("the same key").isEqualTo(answer.refundId());
		RefundState other = gateway.refund(second);
		assertThat(other.status()).isNotEqualTo(RefundState.Status.FAILED);
		assertThat(other.refundId()).isNotEqualTo(answer.refundId());
		assertThat(gateway.checkRefund(answer.refundId()).refundId()).isEqualTo(answer.refundId());
		assertThat(stripe.v1()
			.refunds()
			.list(RefundListParams.builder().setPaymentIntent(paid.getId()).build())
			.getData()).extracting(Refund::getAmount).containsExactlyInAnyOrder(124_200L, 1L);

		Set<String> messages = new TreeSet<>();
		for (Instant end = Instant.now().plusSeconds(40); messages.stream().noneMatch(one -> one.startsWith("refund.updated"))
				&& Instant.now().isBefore(end);) {
			Thread.sleep(4000);
			for (Event event : stripe.v1().events().list(EventListParams.builder().setLimit(50L).build()).getData()) {
				String body = event.getDataObjectDeserializer().getRawJson();
				if (body.contains(answer.refundId()) || body.contains(paid.getId())) {
					messages.add(event.getType() + ", version " + event.getApiVersion());
				}
				if (event.getType().equals("refund.updated") && body.contains(answer.refundId())) {
					String real = stripe.v1().events().retrieve(event.getId()).getLastResponse().body();
					assertThat(gateway.read(real, Webhook.Signature.generateSignatureHeader(real, WEBHOOK_SECRET)).refund())
						.isEqualTo(new Message.RefundRef(answer.refundId(), first.partId(), first.attempt()));
				}
			}
		}
		messages.forEach(System.out::println);
	}

	/** For the comparison. More than ten refunds, because a payment brings only its 10 newest along. */
	@Test
	void looksUpAPaymentWithAllItsRefunds() {
		String paid = gateway.payDemo(new BigDecimal("35.00"), TestCard.VISA, "Comparison (test)").paymentIntentId();
		List<String> refunds = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			refunds.add(gateway.refundDemo(paid, new BigDecimal("0.01")).refundId());
		}
		Instant attempt = Instant.ofEpochMilli(paymentId);
		String part = gateway.refund(new RefundRequest(paymentId, attempt, paid, new BigDecimal("12.42"))).refundId();
		refunds.add(part);
		String page = gateway.open(request("3650.00")).sessionId();

		Map<String, Facts> facts = gateway.lookUp(List.of(paid, "pi_made_up"), List.of(page, "cs_test_made_up"));

		assertThat(facts).as("without the ids that Stripe does not know").containsOnlyKeys(paid, page);
		assertThat(facts.get(paid).status()).isEqualTo(PageState.Status.PAID);
		assertThat(facts.get(paid).received()).isEqualTo(new BigDecimal("35.00"));
		assertThat(facts.get(paid).currency()).isEqualTo("usd");
		assertThat(facts.get(paid).refunds()).extracting(RefundFacts::refundId)
			.containsExactlyInAnyOrderElementsOf(refunds);
		assertThat(facts.get(paid).refunds()).filteredOn(refund -> refund.refundId().equals(part))
			.extracting(RefundFacts::amount, RefundFacts::partId, RefundFacts::attempt)
			.containsExactly(tuple(new BigDecimal("12.42"), paymentId, attempt));
		assertThat(facts.get(page))
			.isEqualTo(new Facts(PageState.Status.OPEN, new BigDecimal("0.00"), "usd", List.of()));

		gateway.close(page);
		assertThat(gateway.lookUp(List.of(), List.of(page)).get(page).status()).isEqualTo(PageState.Status.CLOSED);
	}

	private static <T> List<T> atTheSameMoment(int people, Callable<T> action) throws Exception {
		CyclicBarrier start = new CyclicBarrier(people);
		Callable<T> together = () -> {
			start.await();
			return action.call();
		};
		List<T> answers = new ArrayList<>();
		try (ExecutorService threads = Executors.newFixedThreadPool(people)) {
			for (Future<T> answer : threads.invokeAll(Collections.nCopies(people, together))) {
				answers.add(answer.get());
			}
		}
		return answers;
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
