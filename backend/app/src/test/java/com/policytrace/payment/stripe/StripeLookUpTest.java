package com.policytrace.payment.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.policytrace.AppProperties;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.payment.PaymentGateway.Facts;
import com.policytrace.payment.PaymentGateway.PageState;
import com.policytrace.payment.PaymentGateway.RefundFacts;
import com.policytrace.payment.PaymentGateway.RefundState;
import com.policytrace.payment.PaymentGateway.UnknownIdException;
import com.policytrace.payment.stripe.LocalServer.Answer;
import com.policytrace.payment.stripe.LocalServer.Request;

/** Asking about many payments at once, with the real Stripe library and a server on this machine. */
class StripeLookUpTest {

	static final Answer UNKNOWN = new Answer(404, "{\"error\":{\"type\":\"invalid_request_error\","
			+ "\"code\":\"resource_missing\",\"param\":\"intent\",\"message\":\"No such payment_intent: 'pi_9'\"}}");

	static final Instant ATTEMPT = Instant.parse("2026-12-26T18:00:00.123456Z");

	static final String OURS = refund("re_1", 3500, "succeeded",
			"{\"refund_part_id\":\"3\",\"refund_attempt\":\"" + ATTEMPT + "\",\"app_url\":\"http://localhost:5173\"}");

	final LocalServer stripe = new LocalServer();

	final RecordingLog log = new RecordingLog();

	final StripeGateway gateway = new StripeGateway(new AppProperties("http://localhost:5173", true, null,
			new AppProperties.Stripe("sk_test_do_not_print_me", "whsec_do_not_print_me"), null), log, stripe.address(),
			300);

	@AfterEach
	void close() {
		stripe.close();
	}

	@Test
	void onePaymentIsOneQuestionThatBringsItsRefundsAlong() {
		stripe.answer(200, payment("pi_1", "succeeded", 912500, "usd", false,
				refund("re_2", 1250, "pending", "{}") + "," + OURS));

		assertThat(gateway.lookUp(List.of("pi_1"), List.of())).isEqualTo(Map.of("pi_1",
				new Facts(PageState.Status.PAID, new BigDecimal("9125.00"), "usd", List.of(
						new RefundFacts("re_2", new BigDecimal("12.50"), RefundState.Status.PROCESSING,
								Instant.parse("2026-12-26T18:00:01Z"), null, null),
						new RefundFacts("re_1", new BigDecimal("35.00"), RefundState.Status.SUCCEEDED,
								Instant.parse("2026-12-26T18:00:01Z"), 3L, ATTEMPT)))));

		assertThat(stripe.only().method() + " " + stripe.only().path()).isEqualTo("GET /v1/payment_intents/pi_1");
		assertThat(stripe.only().fields()).isEqualTo(Map.of("expand[0]", "latest_charge.refunds"));
		assertThat(log.entries()).as("the app writes one line for the whole comparison").isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "succeeded, SUCCEEDED", "pending, PROCESSING", "requires_action, PROCESSING", "failed, FAILED",
			"canceled, FAILED" })
	void saysHowEachRefundWent(String status, RefundState.Status expected) {
		stripe.answer(200, payment("pi_1", "succeeded", 912500, "usd", false, refund("re_1", 3500, status, "{}")));

		assertThat(gateway.lookUp(List.of("pi_1"), List.of()).get("pi_1").refunds()).extracting(RefundFacts::status)
			.containsExactly(expected);
	}

	@Test
	void aPageIsAskedAboutByItsOwnId() {
		stripe.answer(request -> new Answer(200, switch (request.path()) {
			case "/v1/checkout/sessions/cs_open" -> page("open", "unpaid", "null");
			case "/v1/checkout/sessions/cs_expired" -> page("expired", "unpaid", "null");
			// The card was declined, and the page is still open.
			case "/v1/checkout/sessions/cs_declined" ->
				page("open", "unpaid", payment("pi_2", "requires_payment_method", 0, "usd", false, ""));
			case "/v1/checkout/sessions/cs_paid" ->
				page("complete", "paid", payment("pi_1", "succeeded", 912500, "usd", false, OURS));
			default -> throw new IllegalStateException(request.path());
		}));

		Map<String, Facts> facts = gateway.lookUp(List.of(),
				List.of("cs_open", "cs_expired", "cs_declined", "cs_paid"));

		BigDecimal nothing = new BigDecimal("0.00");
		assertThat(facts).hasSize(4)
			.containsEntry("cs_open", new Facts(PageState.Status.OPEN, nothing, "usd", List.of()))
			.containsEntry("cs_expired", new Facts(PageState.Status.CLOSED, nothing, "usd", List.of()))
			.containsEntry("cs_declined", new Facts(PageState.Status.OPEN, nothing, "usd", List.of()));
		assertThat(facts.get("cs_paid").status()).isEqualTo(PageState.Status.PAID);
		assertThat(facts.get("cs_paid").received()).isEqualTo(new BigDecimal("9125.00"));
		assertThat(facts.get("cs_paid").refunds()).hasSize(1);
		assertThat(stripe.requests()).hasSize(4)
			.allSatisfy(request -> assertThat(request.fields())
				.isEqualTo(Map.of("expand[0]", "payment_intent.latest_charge.refunds")));
	}

	@Test
	void anotherCurrencyIsReportedAndNotHidden() {
		stripe.answer(200, payment("pi_1", "succeeded", 912500, "eur", false, ""));

		assertThat(gateway.lookUp(List.of("pi_1"), List.of()).get("pi_1").currency()).isEqualTo("eur");
	}

	@Test
	void anIdThatStripeDoesNotKnowIsAnAnswer() {
		stripe.answer(request -> request.path().endsWith("_9") ? UNKNOWN
				: new Answer(200, payment("pi_1", "succeeded", 100, "usd", false, "")));

		assertThat(gateway.lookUp(List.of("pi_9", "pi_1"), List.of("cs_9"))).containsOnlyKeys("pi_1");
		assertThat(log.entries()).isEmpty();
	}

	/** Stripe brings only the 10 newest along. */
	@Test
	void aLongListOfRefundsIsComplete() {
		stripe.answer(request -> {
			if (request.path().equals("/v1/payment_intents/pi_1")) {
				return new Answer(200, payment("pi_1", "succeeded", 912500, "usd", true, refunds(1, 10)));
			}
			boolean secondPage = request.fields().get("starting_after").equals("re_10");
			return new Answer(200, list(secondPage, secondPage ? refunds(11, 110) : refunds(111, 112)));
		});

		List<RefundFacts> refunds = gateway.lookUp(List.of("pi_1"), List.of()).get("pi_1").refunds();

		assertThat(refunds).extracting(RefundFacts::refundId)
			.containsExactlyElementsOf(IntStream.rangeClosed(1, 112).mapToObj(number -> "re_" + number).toList());
		assertThat(stripe.requests()).extracting(Request::path)
			.containsExactly("/v1/payment_intents/pi_1", "/v1/refunds", "/v1/refunds");
		assertThat(stripe.requests().get(1).fields())
			.isEqualTo(Map.of("payment_intent", "pi_1", "limit", "100", "starting_after", "re_10"));
		assertThat(stripe.requests().get(2).fields()).containsEntry("starting_after", "re_110");
	}

	/** Also when two people compare at the same moment. */
	@Test
	void atMostFourQuestionsRunAtTheSameTime() {
		AtomicInteger running = new AtomicInteger();
		AtomicInteger most = new AtomicInteger();
		stripe.answer(request -> {
			most.accumulateAndGet(running.incrementAndGet(), Math::max);
			sleep(50);
			running.decrementAndGet();
			String id = request.path().substring(request.path().lastIndexOf('/') + 1);
			return new Answer(200, payment(id, "succeeded", Long.parseLong(id.substring(3)) * 100, "usd", false, ""));
		});
		List<String> ids = IntStream.rangeClosed(1, 12).mapToObj(number -> "pi_" + number).toList();

		CompletableFuture<Map<String, Facts>> other = CompletableFuture
			.supplyAsync(() -> gateway.lookUp(ids, List.of()));
		Map<String, Facts> facts = gateway.lookUp(ids, List.of());

		assertThat(other.join()).isEqualTo(facts).hasSize(12);
		assertThat(facts.get("pi_7").received()).as("every answer belongs to its question")
			.isEqualTo(new BigDecimal("7.00"));
		assertThat(most.get()).isEqualTo(4);
		assertThat(stripe.requests()).hasSize(24);
	}

	@Test
	void withoutAnyPaymentStripeIsNotAsked() {
		assertThat(gateway.lookUp(List.of(), List.of())).isEmpty();
		assertThat(stripe.requests()).isEmpty();
	}

	/** One bad answer is enough to have no comparison. The other questions are not asked any more. */
	@ParameterizedTest
	@ValueSource(ints = { 401, 404, 429, 500 })
	void aFailureIsLoggedOnceAndStopsTheRest(int status) {
		stripe.answer(status, "{\"error\":{\"message\":\"Invalid API Key: sk_test_do_not_print_me\"}}");
		List<String> ids = IntStream.rangeClosed(1, 400).mapToObj(number -> "pi_" + number).toList();

		assertThatExceptionOfType(ServiceUnavailableException.class).isThrownBy(() -> gateway.lookUp(ids, List.of()))
			.satisfies(e -> assertThat(e.service()).isEqualTo(IntegrationLog.STRIPE))
			.isNotInstanceOf(UnknownIdException.class);

		assertThat(log.entries()).hasSize(1);
		assertThat(log.last().ok()).isFalse();
		assertThat(log.last().action()).isEqualTo("Compare with Stripe");
		assertThat(log.last().summary()).contains("status " + status).doesNotContain("do_not_print_me");
		assertThat(stripe.requests()).extracting(Request::path).doesNotContain("/v1/payment_intents/pi_400");
	}

	@Test
	void whenStripeDoesNotAnswerNobodyWaitsForEveryPayment() {
		stripe.hang();
		List<String> ids = IntStream.rangeClosed(1, 40).mapToObj(number -> "pi_" + number).toList();
		Instant start = Instant.now();

		assertThatExceptionOfType(ServiceUnavailableException.class).isThrownBy(() -> gateway.lookUp(ids, List.of()));

		assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(5));
		assertThat(log.entries()).hasSize(1);
		assertThat(log.last().summary()).isEqualTo("Stripe did not answer.");
	}

	@Test
	void aRefundInAStateWeDoNotKnowIsAFailureAndNotAGuess() {
		stripe.answer(200, payment("pi_1", "succeeded", 100, "usd", false, refund("re_1", 100, "something_new", "{}")));

		assertThatExceptionOfType(ServiceUnavailableException.class)
			.isThrownBy(() -> gateway.lookUp(List.of("pi_1"), List.of()));

		assertThat(log.entries()).hasSize(1);
		assertThat(log.last().summary()).isEqualTo("Stripe gave an unexpected state: something_new.");
	}

	/** For the check button: asking again cannot help, so it is not the same as no answer. */
	@Test
	void aSingleQuestionAboutAnUnknownIdSaysSo() {
		stripe.answer(request -> UNKNOWN);

		assertThatExceptionOfType(UnknownIdException.class).isThrownBy(() -> gateway.check("cs_9"));
		assertThatExceptionOfType(UnknownIdException.class).isThrownBy(() -> gateway.checkRefund("re_9"));

		assertThat(log.entries()).hasSize(2).noneMatch(RecordingLog.Entry::ok);
	}

	/** @param more whether Stripe has more refunds than these */
	private static String payment(String id, String status, long cents, String currency, boolean more, String refunds) {
		return """
				{"id":"%s","object":"payment_intent","status":"%s","amount_received":%d,"currency":"%s",
				 "latest_charge":{"id":"ch_1","object":"charge","refunds":%s}}"""
			.formatted(id, status, cents, currency, list(more, refunds));
	}

	private static String page(String status, String paymentStatus, String payment) {
		return """
				{"id":"cs_1","object":"checkout.session","status":"%s","payment_status":"%s","currency":"usd",
				 "payment_intent":%s}""".formatted(status, paymentStatus, payment);
	}

	private static String list(boolean more, String refunds) {
		return "{\"object\":\"list\",\"has_more\":" + more + ",\"url\":\"/v1/refunds\",\"data\":[" + refunds + "]}";
	}

	private static String refunds(int first, int last) {
		return String.join(",", IntStream.rangeClosed(first, last)
			.mapToObj(number -> refund("re_" + number, 100, "succeeded", "{}"))
			.toList());
	}

	private static String refund(String id, long cents, String status, String notes) {
		return """
				{"id":"%s","object":"refund","amount":%d,"currency":"usd","status":"%s","created":1798308001,
				 "metadata":%s}"""
			.formatted(id, cents, status, notes);
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}

}
