package com.policytrace.payment.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.payment.PaymentGateway.InvalidSignatureException;
import com.policytrace.payment.PaymentGateway.Message;
import com.policytrace.payment.PaymentGateway.Page;
import com.policytrace.payment.PaymentGateway.PageRequest;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.payment.stripe.LocalServer.Answer;
import com.policytrace.payment.stripe.LocalServer.Request;

/** The real gateway and the real Stripe library, talking to a server on this machine. */
class StripeGatewayTest {

	static final String KEY = "sk_test_do_not_print_me";

	static final String WEBHOOK_SECRET = "whsec_do_not_print_me";

	static final String APP_URL = "http://localhost:5173";

	static final Instant CREATED_AT = Instant.parse("2026-12-26T18:00:00.123456Z");

	static final String KEY_OF_PAYMENT_7 = "payment 7 2026-12-26T18:00:00.123456Z http://localhost:5173/payments/7";

	static final String PAID = """
			{"id":"cs_1","object":"checkout.session","status":"complete","payment_status":"paid","url":null,
			 "payment_intent":{"id":"pi_1","object":"payment_intent","amount_received":912500,"currency":"usd",
			  "latest_charge":{"id":"ch_1","object":"charge","payment_method_details":{"type":"card",
			   "card":{"brand":"visa","last4":"4242","fingerprint":"abc123"}}}}}""";

	static final String OPEN = """
			{"id":"cs_1","object":"checkout.session","status":"open","payment_status":"unpaid",
			 "url":"https://checkout.stripe.example/cs_1"}""";

	static final String EXPIRED = """
			{"id":"cs_1","object":"checkout.session","status":"expired","payment_status":"unpaid","url":null}""";

	static final String NOT_OPEN_ANY_MORE = """
			{"error":{"type":"invalid_request_error","message":"Only open sessions can be expired."}}""";

	static final Answer KEY_IN_USE = new Answer(409,
			"{\"error\":{\"type\":\"idempotency_error\",\"code\":\"idempotency_key_in_use\",\"message\":\"x\"}}");

	final LocalServer stripe = new LocalServer();

	final RecordingLog log = new RecordingLog();

	final StripeGateway gateway = gateway(300);

	@AfterEach
	void nothingSecretWasLogged() {
		stripe.close();
		assertThat(log.entries()).allSatisfy(entry -> {
			assertThat(entry.service()).isEqualTo(IntegrationLog.STRIPE);
			assertThat(entry.summary()).isNotBlank().doesNotContain("do_not_print_me", "@");
		});
	}

	@Test
	void opensOnePageForCardsInDollars() {
		stripe.answer(StripeGatewayTest::opened);

		Page page = gateway.open(request(7, "9125.00"));

		assertThat(page).isEqualTo(new Page("cs_1", "https://checkout.stripe.example/cs_1"));
		Request sent = stripe.only();
		assertThat(sent.method() + " " + sent.path()).isEqualTo("POST /v1/checkout/sessions");
		assertThat(sent.header("Authorization")).isEqualTo("Bearer " + KEY);
		// The whole list. So there is no shipping, tip, discount or optional item, and no old payment_method_types,
		// which Stripe refuses for new pages.
		assertThat(sent.fields()).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(Map.entry("mode", "payment"),
				Map.entry("allowed_payment_method_types[0]", "card"),
				Map.entry("wallet_options[link][display]", "never"),
				Map.entry("adaptive_pricing[enabled]", "false"), Map.entry("automatic_tax[enabled]", "false"),
				Map.entry("allow_promotion_codes", "false"),
				Map.entry("customer_email", "owner@maplestreet.example"),
				Map.entry("line_items[0][quantity]", "1"),
				Map.entry("line_items[0][adjustable_quantity][enabled]", "false"),
				Map.entry("line_items[0][price_data][currency]", "usd"),
				Map.entry("line_items[0][price_data][unit_amount]", "912500"),
				Map.entry("line_items[0][price_data][product_data][name]", "Policy GL-100001"),
				Map.entry("success_url", APP_URL + "/payments/7"), Map.entry("cancel_url", APP_URL + "/payments/7"),
				Map.entry("metadata[payment_id]", "7"), Map.entry("metadata[app_url]", APP_URL),
				Map.entry("payment_intent_data[description]", "Policy GL-100001"),
				Map.entry("payment_intent_data[metadata][payment_id]", "7"),
				Map.entry("payment_intent_data[metadata][app_url]", APP_URL)));
		assertThat(log.last()).isEqualTo(new RecordingLog.Entry("service:stripe", "Open payment page", "cs_1", true,
				"Opened a page for payment 7, $9,125.00."));
	}

	@Test
	void theSamePaymentAlwaysHasTheSameKey() {
		stripe.answer(StripeGatewayTest::opened);

		gateway.open(request(7, "9125.00"));
		gateway.open(request(7, "9125.00"));

		assertThat(stripe.requests()).hasSize(2)
			.extracting(sent -> sent.header("Idempotency-Key"))
			.containsOnly(KEY_OF_PAYMENT_7);
	}

	@Test
	void anotherPaymentOpensAnotherPage() {
		stripe.answer(StripeGatewayTest::opened);

		gateway.open(request(7, "9125.00"));
		gateway.open(request(8, "9125.00"));
		gateway.open(request(7, CREATED_AT.plusSeconds(1), "9125.00"));

		assertThat(stripe.requests()).extracting(sent -> sent.header("Idempotency-Key"))
			.as("another id, and the same id in a recreated database")
			.doesNotHaveDuplicates();
	}

	@ParameterizedTest
	@CsvSource({ "3650.00, 365000", "35, 3500", "0.5, 50", "1035.10, 103510", "999999.99, 99999999" })
	void sendsExactCents(String amount, String cents) {
		stripe.answer(StripeGatewayTest::opened);

		gateway.open(request(7, amount));

		assertThat(stripe.only().fields()).containsEntry("line_items[0][price_data][unit_amount]", cents);
	}

	@Test
	void refusesPartsOfACentInsteadOfRounding() {
		assertThatThrownBy(() -> gateway.open(request(7, "10.005"))).isInstanceOf(ArithmeticException.class);

		assertThat(stripe.requests()).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "912501, usd", "912499, usd", "912500, eur" })
	void aPageWithAnotherAmountIsClosedAndNeverShown(String cents, String currency) {
		stripe.answer(request -> new Answer(200,
				request.path().endsWith("/expire") ? EXPIRED : page(cents, currency)));

		assertThatExceptionOfType(ServiceUnavailableException.class)
			.isThrownBy(() -> gateway.open(request(7, "9125.00")));

		assertThat(stripe.requests()).extracting(Request::path)
			.containsExactly("/v1/checkout/sessions", "/v1/checkout/sessions/cs_1/expire");
		assertThat(log.entries()).extracting(RecordingLog.Entry::ok, RecordingLog.Entry::summary)
			.containsExactly(
					tuple(false, "The page asks for " + cents + " cents in " + currency
							+ " instead of $9,125.00, so we close it."),
					tuple(true, "Closed the page. It was not paid."));
	}

	@Test
	void aPageThatDoesNotSayItsAmountIsNeverShown() {
		stripe.answer(request -> new Answer(200, request.path().endsWith("/expire") ? EXPIRED : OPEN));

		assertThatExceptionOfType(ServiceUnavailableException.class)
			.isThrownBy(() -> gateway.open(request(7, "9125.00")));
	}

	/** Stripe refuses the second click as long as it still works on the first one. */
	@ParameterizedTest
	@ValueSource(longs = { 1500, 3000 })
	void twoClicksAtTheSameMomentGetTheSamePage(long stripeTakes) throws Exception {
		AtomicInteger pages = new AtomicInteger();
		AtomicReference<String> ready = new AtomicReference<>();
		stripe.answer(request -> {
			if (ready.get() == null && pages.incrementAndGet() > 1) {
				return KEY_IN_USE;
			}
			if (ready.get() == null) {
				sleep(stripeTakes);
				ready.set(opened(request).body());
			}
			return new Answer(200, ready.get());
		});
		StripeGateway patient = gateway(5000);

		try (ExecutorService clicks = Executors.newFixedThreadPool(2)) {
			Future<Page> first = clicks.submit(() -> patient.open(request(7, "9125.00")));
			sleep(100);
			Future<Page> second = clicks.submit(() -> patient.open(request(7, "9125.00")));

			assertThat(second.get()).isEqualTo(first.get())
				.isEqualTo(new Page("cs_1", "https://checkout.stripe.example/cs_1"));
		}
		assertThat(stripe.requests()).as("the second click was refused at first").hasSizeGreaterThan(3);
		assertThat(log.entries()).allMatch(RecordingLog.Entry::ok);
	}

	@Test
	void theSecondClickDoesNotWaitForever() {
		stripe.answer(request -> KEY_IN_USE);
		Instant start = Instant.now();

		assertUnavailable(() -> gateway.open(request(7, "9125.00")));

		assertThat(Duration.between(start, Instant.now())).isBetween(Duration.ofSeconds(8), Duration.ofSeconds(10));
	}

	@Test
	void anyOtherConflictFailsWithoutWaiting() {
		stripe.answer(409, "{\"error\":{\"type\":\"invalid_request_error\",\"code\":\"lock_timeout\"}}");

		assertUnavailable(() -> gateway.open(request(7, "9125.00")));

		assertThat(stripe.requests()).hasSize(2);
	}

	@Test
	void aPaymentInAnotherCurrencyIsNeverAReceipt() {
		stripe.answer(200, PAID.replace("\"usd\"", "\"eur\""));

		assertUnavailable(() -> gateway.check("cs_1"));

		assertThat(log.last().summary()).isEqualTo("The payment is in eur and not in US dollars.");
	}

	@Test
	void aPaidPageComesWithItsReceiptInOneCall() {
		stripe.answer(200, PAID);

		PageState state = gateway.check("cs_1");

		assertThat(state.status()).isEqualTo(PageState.Status.PAID);
		assertThat(state.url()).isNull();
		assertThat(state.receipt().paymentIntentId()).isEqualTo("pi_1");
		assertThat(state.receipt().amount()).isEqualTo(new BigDecimal("9125.00"));
		assertThat(state.receipt().cardBrand()).isEqualTo("visa");
		assertThat(state.receipt().cardLast4()).isEqualTo("4242");
		assertThat(state.receipt().cardFingerprint()).isEqualTo("abc123");
		assertThat(stripe.only().path()).isEqualTo("/v1/checkout/sessions/cs_1");
		assertThat(stripe.only().fields()).containsEntry("expand[0]", "payment_intent.latest_charge");
		assertThat(log.last().summary()).isEqualTo("Paid $9,125.00 with visa ending in 4242.");
	}

	@Test
	void onlyAnOpenPageHasAnAddress() {
		stripe.answer(200, OPEN);
		assertThat(gateway.check("cs_1")).isEqualTo(
				new PageState(PageState.Status.OPEN, "https://checkout.stripe.example/cs_1", null));

		stripe.answer(200, EXPIRED);
		assertThat(gateway.check("cs_1")).isEqualTo(new PageState(PageState.Status.CLOSED, null, null));
	}

	@Test
	void aPageThatIsCompleteButNotPaidIsNeverCalledPaid() {
		stripe.answer(200, PAID.replace("\"paid\"", "\"unpaid\""));

		assertUnavailable(() -> gateway.check("cs_1"));
	}

	@Test
	void closesAnOpenPage() {
		stripe.answer(200, EXPIRED);

		assertThat(gateway.close("cs_1")).isEqualTo(new PageState(PageState.Status.CLOSED, null, null));

		assertThat(stripe.only().method() + " " + stripe.only().path())
			.isEqualTo("POST /v1/checkout/sessions/cs_1/expire");
	}

	@Test
	void whenStripeRefusesToCloseItSaysWhatReallyHappened() {
		stripe.answer(refusingToClose(PAID));
		assertThat(gateway.close("cs_1").status()).isEqualTo(PageState.Status.PAID);

		stripe.answer(refusingToClose(EXPIRED));
		assertThat(gateway.close("cs_1").status()).isEqualTo(PageState.Status.CLOSED);
	}

	@Test
	void aPageThatStaysOpenIsNotReportedAsClosed() {
		stripe.answer(refusingToClose(OPEN));

		assertUnavailable(() -> gateway.close("cs_1"));
	}

	@Test
	void sendsAWholePaymentBackOnce() {
		stripe.answer(200, "{\"id\":\"re_1\",\"object\":\"refund\",\"amount\":912500,\"status\":\"succeeded\"}");

		gateway.sendBack("pi_1");
		gateway.sendBack("pi_1");

		assertThat(stripe.requests()).allSatisfy(sent -> {
			assertThat(sent.method() + " " + sent.path()).isEqualTo("POST /v1/refunds");
			assertThat(sent.header("Idempotency-Key")).isEqualTo("send back pi_1");
			assertThat(sent.fields()).isEqualTo(Map.of("payment_intent", "pi_1"));
		});
		assertThat(log.last().summary()).isEqualTo("Sent $9,125.00 back, refund re_1.");
	}

	@Test
	void aPaymentThatWasAlreadySentBackIsFine() {
		stripe.answer(400,
				"{\"error\":{\"type\":\"invalid_request_error\",\"code\":\"charge_already_refunded\",\"message\":\"x\"}}");

		gateway.sendBack("pi_1");

		assertThat(log.last().ok()).isTrue();
	}

	@Test
	void aFailedRefundIsNotCalledSentBack() {
		stripe.answer(200, "{\"id\":\"re_1\",\"object\":\"refund\",\"amount\":912500,\"status\":\"failed\"}");

		assertUnavailable(() -> gateway.sendBack("pi_1"));
	}

	@Test
	void repeatsOnceWithTheSameKeyWhenStripeHasAProblem() {
		stripe.answer(request -> stripe.requests().size() == 1 ? new Answer(500, "{\"error\":{\"message\":\"x\"}}")
				: opened(request));

		assertThat(gateway.open(request(7, "9125.00")).sessionId()).isEqualTo("cs_1");

		assertThat(stripe.requests()).hasSize(2)
			.extracting(sent -> sent.header("Idempotency-Key"))
			.containsOnly(KEY_OF_PAYMENT_7);
	}

	@Test
	void givesUpAfterTheSecondTry() {
		stripe.answer(500, "{\"error\":{\"message\":\"x\"}}");

		assertUnavailable(() -> gateway.check("cs_1"));

		assertThat(stripe.requests()).hasSize(2);
	}

	@Test
	void doesNotWaitLongForAnAnswer() {
		stripe.hang();
		Instant start = Instant.now();

		assertUnavailable(() -> gateway.check("cs_1"));

		assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(5));
		assertThat(stripe.requests()).hasSize(2);
		assertThat(log.last().summary()).isEqualTo("Stripe did not answer.");
	}

	@Test
	void reportsAServerThatIsGone() {
		stripe.close();

		assertUnavailable(() -> gateway.close("cs_1"));
	}

	@Test
	void keepsStripesOwnWordsOutOfTheError() {
		stripe.answer(401, "{\"error\":{\"type\":\"invalid_request_error\",\"message\":\"Invalid API Key: " + KEY
				+ " for owner@maplestreet.example\"}}");

		assertUnavailable(() -> gateway.open(request(7, "9125.00")));

		assertThat(log.last().summary()).contains("status 401");
	}

	@Test
	void anAnswerThatIsNotJsonIsAFailure() {
		stripe.answer(200, "<html>Gateway</html>");

		assertUnavailable(() -> gateway.check("cs_1"));
	}

	@Test
	void readsAPaidPage() {
		assertThat(read(event("checkout.session.completed", "cs_1", "")))
			.isEqualTo(new Message("evt_1", Message.Type.PAGE_PAID, "cs_1", 7L, null));
	}

	@Test
	void readsAClosedPage() {
		assertThat(read(event("checkout.session.expired", "cs_1", "")))
			.isEqualTo(new Message("evt_1", Message.Type.PAGE_CLOSED, "cs_1", 7L, null));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "card_declined | generic_decline | The card was declined.",
					"card_declined | insufficient_funds | The card has insufficient funds.",
					"card_declined | stolen_card | The card was declined.",
					"expired_card | | The card has expired.",
					"incorrect_cvc | incorrect_cvc | The security code of the card is wrong.",
					"processing_error | | The card could not be processed. Please try again.",
					"something_new | | The card was declined." })
	void readsADeclinedCardInPlainWords(String code, String declineCode, String reason) {
		String error = declineCode == null ? "{\"code\":\"" + code + "\"}"
				: "{\"code\":\"" + code + "\",\"decline_code\":\"" + declineCode + "\"}";

		assertThat(read(event("payment_intent.payment_failed", "pi_1", ",\"last_payment_error\":" + error)))
			.isEqualTo(new Message("evt_1", Message.Type.CARD_DECLINED, null, 7L, reason));
	}

	@Test
	void otherMessagesAreOther() {
		Message other = new Message("evt_1", Message.Type.OTHER, null, null, null);

		assertThat(read(event("payment_intent.succeeded", "pi_1", ""))).isEqualTo(other);
		assertThat(read("{\"id\":\"evt_1\",\"object\":\"event\",\"type\":\"checkout.session.completed\","
				+ "\"data\":{\"object\":{\"id\":\"cs_1\",\"object\":\"checkout.session\",\"metadata\":{}}}}"))
			.as("a page that this app did not open")
			.isEqualTo(other);
		assertThat(read(event("payment_intent.payment_failed", "pi_1", "").replace(APP_URL, "https://live.example")))
			.as("payment 7 of another copy of this app")
			.isEqualTo(other);
	}

	@Test
	void refusesAMessageThatSomeoneChanged() {
		String body = event("checkout.session.completed", "cs_1", "");
		String signature = signature(body, WEBHOOK_SECRET, Instant.now());

		assertRefused(body.replace("cs_1", "cs_2"), signature);
	}

	@Test
	void refusesAMessageSignedWithAnotherSecret() {
		String body = event("checkout.session.completed", "cs_1", "");

		assertRefused(body, signature(body, "whsec_other", Instant.now()));
	}

	@Test
	void refusesAnOldMessage() {
		String body = event("checkout.session.completed", "cs_1", "");

		assertRefused(body, signature(body, WEBHOOK_SECRET, Instant.now().minusSeconds(301)));
		assertThat(gateway.read(body, signature(body, WEBHOOK_SECRET, Instant.now().minusSeconds(240))).type())
			.isEqualTo(Message.Type.PAGE_PAID);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "nonsense", "t=1", "t=x,v1=y" })
	void refusesAMissingOrBrokenSignature(String signature) {
		assertRefused(event("checkout.session.completed", "cs_1", ""), signature);
		assertRefused("not even json", signature);
	}

	private StripeGateway gateway(int readTimeoutMs) {
		return new StripeGateway(
				new AppProperties(APP_URL, true, null, new AppProperties.Stripe(KEY, WEBHOOK_SECRET), null), log,
				stripe.address(), readTimeoutMs);
	}

	/** Like Stripe: a new page asks for what the request said. */
	private static Answer opened(Request request) {
		return new Answer(200, page(request.fields().get("line_items[0][price_data][unit_amount]"),
				request.fields().get("line_items[0][price_data][currency]")));
	}

	private static String page(String cents, String currency) {
		return OPEN.replace("}", ",\"amount_total\":" + cents + ",\"currency\":\"" + currency + "\"}");
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}

	private Message read(String body) {
		return gateway.read(body, signature(body, WEBHOOK_SECRET, Instant.now()));
	}

	private void assertRefused(String body, String signature) {
		assertThatExceptionOfType(InvalidSignatureException.class).isThrownBy(() -> gateway.read(body, signature));
	}

	/** Worked out here and not by Stripe's library, so the test does not check the library against itself. */
	private static String signature(String body, String secret, Instant time) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			byte[] sum = mac.doFinal((time.getEpochSecond() + "." + body).getBytes(StandardCharsets.UTF_8));
			return "t=" + time.getEpochSecond() + ",v1=" + HexFormat.of().formatHex(sum);
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	/** With an old Stripe version, like a webhook that was created before the library was updated. */
	private static String event(String type, String objectId, String more) {
		return """
				{"id":"evt_1","object":"event","api_version":"2024-06-20","type":"%s","data":{"object":{"id":"%s",
				 "object":"x","metadata":{"payment_id":"7","app_url":"%s"}%s}}}"""
			.formatted(type, objectId, APP_URL, more);
	}

	private static Function<Request, Answer> refusingToClose(String realState) {
		return request -> request.path().endsWith("/expire") ? new Answer(400, NOT_OPEN_ANY_MORE)
				: new Answer(200, realState);
	}

	private void assertUnavailable(ThrowingCallable call) {
		assertThatExceptionOfType(ServiceUnavailableException.class).isThrownBy(call).satisfies(e -> {
			assertThat(e.service()).isEqualTo(IntegrationLog.STRIPE);
			assertThat(Throwables.getStackTrace(e)).doesNotContain("do_not_print_me", "@");
		});
		assertThat(log.last().ok()).isFalse();
	}

	private static PageRequest request(long paymentId, String amount) {
		return request(paymentId, CREATED_AT, amount);
	}

	private static PageRequest request(long paymentId, Instant createdAt, String amount) {
		return new PageRequest(paymentId, createdAt, new BigDecimal(amount), "Policy GL-100001",
				"owner@maplestreet.example", APP_URL + "/payments/" + paymentId);
	}

}
