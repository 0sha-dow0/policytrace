package com.policytrace.refund;

import static com.policytrace.DatabaseLocks.waitUntilBlocked;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static com.policytrace.fake.FakeStripe.MASTERCARD;
import static com.policytrace.fake.FakeStripe.VISA;
import static com.policytrace.refund.RefundStory.JUN_15;
import static com.policytrace.refund.RefundStory.JUN_8;
import static com.policytrace.refund.RefundStory.OCT_1;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.InJuly2026;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeStripe;
import com.policytrace.payment.OneAtATime;
import com.policytrace.payment.PaymentGateway.RefundState;

/** Several clicks and messages at the same moment, over real HTTP. The money goes back once. */
@InJuly2026
class RefundConcurrencyTest {

	@LocalServerPort
	int port;

	@Autowired
	ApplicationContext app;

	@Autowired
	FakeStripe stripe;

	@Autowired
	OneAtATime oneAtATime;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transaction;

	final ExecutorService people = Executors.newFixedThreadPool(5);

	final AtomicBoolean first = new AtomicBoolean(true);

	RefundStory story;

	long visa;

	@BeforeEach
	void anActivePolicy() {
		story = new RefundStory(port, app);
		visa = story.page().get("payments").get(0).get("id").longValue();
	}

	@AfterEach
	void stop() throws InterruptedException {
		stripe.reset();
		people.shutdownNow();
		assertThat(people.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
	}

	/** Same key: a double click. Other key: another device. */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void twoClicksOnConfirmSendTheMoneyOnce(boolean sameKey) throws Exception {
		story.cancel(OCT_1, "INSURER");
		TestBrowser secondTab = new TestBrowser(story.customer);
		String body = "{\"cardId\":\"" + visa + "\"}";
		String[] key = key();
		stripe.beforeAnswer(action -> untilAnotherOneWaits());

		List<HttpResponse<String>> answers = together(() -> story.confirm(story.customer, body, key),
				() -> story.confirm(secondTab, body, sameKey ? key : key()));

		assertThat(answers).extracting(HttpResponse::statusCode)
			.containsExactlyInAnyOrder(200, sameKey ? 200 : 409);
		assertSentBackOnce("920.00");
	}

	@Test
	void twoClicksOnRetryMakeOneNewRefund() throws Exception {
		story.cancel(OCT_1, "INSURER");
		stripe.refundsGo(part -> RefundState.Status.FAILED);
		story.confirm(VISA);
		stripe.reset();
		stripe.beforeAnswer(action -> untilAnotherOneWaits());

		List<HttpResponse<String>> answers = together(() -> story.retry(story.customer, key()),
				() -> story.retry(story.broker, key()));

		assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
		assertThat(stripe.refundsOf(visa)).as("the failed one and the new one").hasSize(2);
		assertThat(stripe.refunded(visa)).isEqualTo(new BigDecimal("920.00"));
	}

	/** The broker compares with Stripe at this moment and sees a refund that Stripe has not confirmed. */
	@Test
	void checkingARefundWhileItIsBeingSentSendsItOnce() throws Exception {
		story.cancel(OCT_1, "INSURER");
		String card = "{\"cardId\":\"" + visa + "\"}";
		stripe.beforeAnswer(action -> untilAnotherOneWaits());

		List<HttpResponse<String>> answers = together(() -> story.confirm(story.customer, card, key()),
				() -> story.broker.post("/api/reconciliation/check",
						"{\"kind\":\"REFUND\",\"id\":" + partBeingSent() + "}"));

		assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 204);
		assertSentBackOnce("920.00");
	}

	/** Waits until the customer's choice is saved. */
	private long partBeingSent() {
		Instant deadline = Instant.now().plusSeconds(20);
		Optional<Long> part;
		do {
			assertThat(Instant.now()).as("the refund should be saved").isBefore(deadline);
			part = jdbc.sql("""
					select t.id from refund_parts t join refunds r on r.id = t.refund_id
					where r.policy_id = ? and t.status = 'PROCESSING'
					""").param(story.policyId).query(Long.class).optional();
		}
		while (part.isEmpty());
		return part.get();
	}

	@Test
	void messagesAndPeopleAtOnceSaveOneSuccess() throws Exception {
		story.cancel(OCT_1, "INSURER");
		stripe.refundsGo(part -> RefundState.Status.PROCESSING);
		story.confirm(VISA);
		String atStripe = stripe.refundsOf(visa).getFirst();
		stripe.refundGoes(atStripe, RefundState.Status.SUCCEEDED);
		String path = "/api/refunds/" + story.refund().id();
		Callable<HttpResponse<String>> message = () -> story.send(stripe.refundChanged(atStripe));

		List<HttpResponse<String>> answers = whileThePolicyIsLocked(4, message, message, message,
				() -> story.customer.get(path));

		assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200);
		assertSentBackOnce("920.00");
	}

	/** Either the card was chosen first and the correction has to wait, or the amount changed first. Never both. */
	@Test
	void choosingACardWhileTheBrokerCorrects() throws Exception {
		story.addHiredAuto(JUN_8);
		story.payWith(MASTERCARD);
		story.correctDate(JUN_15);
		ok(story.approveCredit());
		String choose = "/api/refunds/" + story.refund().id() + "/confirm";
		String correct = story.datePath(RefundStory.AUTO);
		String newDate = RefundStory.dateBody(story.version(), RefundStory.day(JUN_15 - 1));

		List<HttpResponse<String>> answers = whileThePolicyIsLocked(2,
				() -> story.customer.post(choose, "{\"cardId\":\"" + visa + "\"}", key()),
				() -> story.broker.post(correct, newDate, key()));

		boolean corrected = answers.getLast().statusCode() == 200;
		if (!corrected) {
			assertThat(error(answers.getLast(), 409, "NOT_POSSIBLE_NOW")).isEqualTo(RefundTest.BEING_SENT);
		}
		if (answers.getFirst().statusCode() == 200) {
			assertThat(stripe.refunded(visa)).isEqualTo(new BigDecimal("35.00"));
			// The refund can finish before the correction gets its turn. Then the correction is a new charge.
			assertThat(story.account())
				.isEqualTo("due " + (corrected ? "5.00" : "0.00") + ", credit 0.00, in progress 0.00");
		}
		else {
			error(answers.getFirst(), 409, "NOT_POSSIBLE_NOW");
			assertThat(corrected).isTrue();
			assertThat(stripe.refunded(visa)).isZero();
			assertThat(story.refundInWords()).isEqualTo("WAITING_FOR_CARD 30.00 []");
		}
	}

	@Test
	void twoBrokersCancellingAtOnceCancelOnce() throws Exception {
		long version = story.version();
		TestBrowser secondTab = new TestBrowser(story.broker);

		List<HttpResponse<String>> answers = whileThePolicyIsLocked(2,
				() -> story.tryToCancel(story.broker, OCT_1, "INSURER", version, key()),
				() -> story.tryToCancel(secondTab, OCT_1, "CUSTOMER", version, key()));

		assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
		assertThat(story.refunds()).hasSize(1);
	}

	private void assertSentBackOnce(String amount) {
		assertThat(story.refund().status()).isEqualTo(RefundStatus.SUCCEEDED);
		assertThat(stripe.refundsOf(visa)).hasSize(1);
		assertThat(stripe.refunded(visa)).isEqualTo(new BigDecimal(amount));
		assertThat(story.refundEvents()).filteredOn(event -> event.startsWith("REFUND_SUCCEEDED")).hasSize(1);
		assertThat(story.refundEvents()).filteredOn(event -> event.startsWith("REFUND_CONFIRMED")).hasSize(1);
	}

	/** Holds the first request inside Stripe until the second one has arrived. */
	private void untilAnotherOneWaits() {
		if (first.compareAndSet(true, false)) {
			Instant deadline = Instant.now().plusSeconds(20);
			while (!oneAtATime.someoneIsWaiting(story.policyId)) {
				assertThat(Instant.now()).as("a second request should be waiting").isBefore(deadline);
				Thread.onSpinWait();
			}
		}
	}

	@SafeVarargs
	private List<HttpResponse<String>> together(Callable<HttpResponse<String>>... actions) throws Exception {
		return results(Stream.of(actions).map(people::submit).toList());
	}

	/** All of them have arrived and wait for the policy before the first one goes on. */
	@SafeVarargs
	private List<HttpResponse<String>> whileThePolicyIsLocked(int waiting, Callable<HttpResponse<String>>... actions)
			throws Exception {
		return results(transaction.execute(status -> {
			jdbc.sql("select id from policies where id = ? for no key update")
				.param(story.policyId)
				.query(Long.class)
				.single();
			List<Future<HttpResponse<String>>> started = Stream.of(actions).map(people::submit).toList();
			waitUntilBlocked(jdbc, waiting);
			return started;
		}));
	}

	private static List<HttpResponse<String>> results(List<Future<HttpResponse<String>>> started) throws Exception {
		List<HttpResponse<String>> answers = new ArrayList<>();
		for (Future<HttpResponse<String>> future : started) {
			answers.add(future.get(30, TimeUnit.SECONDS));
		}
		return answers;
	}

}
