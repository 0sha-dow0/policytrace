package com.policytrace.payment;

import static com.policytrace.DatabaseLocks.waitUntilBlocked;
import static com.policytrace.Story.change;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.fake.FakeStripe.SignedMessage;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;
import com.policytrace.signing.SigningGateway.State;

/**
 * Several things at the same moment, over real HTTP and against the real database. No sleeps. All threads meet
 * inside the fake Stripe or DocuSign, so each has read the old state before any of them saves. Or the first one is
 * held up until the others are waiting for it.
 */
@IntegrationTest
class PaymentConcurrencyTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@Autowired
	OneAtATime oneAtATime;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transaction;

	final ExecutorService people = Executors.newFixedThreadPool(5);

	@AfterEach
	void stop() throws InterruptedException {
		stripe.reset();
		docusign.reset();
		people.shutdownNow();
		assertThat(people.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
	}

	/** Stripe takes so long that the second click arrives. Same key: a double click. Other key: another device. */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void twoPayClicksEndOnTheSameOpenPage(boolean sameKey) throws Exception {
		Story story = new Story(port).issued().signed(docusign);
		TestBrowser secondTab = new TestBrowser(story.customer);
		String path = "/api/policies/" + story.policyId + "/payments";
		String[] key = Story.key();
		stripe.beforeAnswer(slowUntilAnotherOneArrives(story));

		List<HttpResponse<String>> answers = together(() -> story.customer.post(path, null, key),
				() -> secondTab.post(path, null, sameKey ? key : Story.key()));

		assertThat(created(answers.get(0))).isEqualTo(created(answers.get(1)));
		long payment = created(answers.get(0)).get("id").longValue();
		assertThat(story.payment(payment).get("url")).isEqualTo(created(answers.get(0)).get("url"));
		assertThat(story.page().get("payments")).extracting(row -> row.get("status").stringValue())
			.containsExactly("PENDING");
	}

	/** Stripe does not answer the first click. The second one was waiting, and opens a page of its own. */
	@Test
	void aFailedClickDoesNotStopTheOtherOne() throws Exception {
		Story story = new Story(port).issued().signed(docusign);
		TestBrowser secondTab = new TestBrowser(story.customer);
		Consumer<String> slow = slowUntilAnotherOneArrives(story);
		AtomicBoolean first = new AtomicBoolean(true);
		stripe.beforeAnswer(action -> {
			slow.accept(action);
			if (first.compareAndSet(true, false)) {
				throw new ServiceUnavailableException(IntegrationLog.STRIPE, "No answer in time", null);
			}
		});

		List<HttpResponse<String>> answers = together(() -> story.pay(story.customer), () -> story.pay(secondTab));

		assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(502, 201);
		JsonNode link = created(answers.stream().filter(answer -> answer.statusCode() == 201).findFirst().orElseThrow());
		assertThat(story.payment(link.get("id").longValue()).get("url")).isEqualTo(link.get("url"));
		assertThat(story.page().get("payments")).extracting(row -> row.get("status").stringValue())
			.containsExactly("PENDING", "FAILED");
	}

	@Test
	void theMessageAndTheReturningCustomerTogetherAreOnePayment() throws Exception {
		Story story = new Story(port).issued().signed(docusign);
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(payment));
		stripe.beforeAnswer(meet(2));

		List<HttpResponse<String>> answers = together(() -> send(message),
				() -> story.customer.get("/api/payments/" + payment));

		assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(200, 200);
		assertPaidOnce(story);
	}

	/** Five threads and five database connections. It also shows that nobody needs two connections at once. */
	@Test
	void theSameMessageFiveTimesAtOnceIsOnePayment() throws Exception {
		Story story = new Story(port).issued().signed(docusign);
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(payment));
		stripe.beforeAnswer(meet(5));

		List<HttpResponse<String>> answers = together(() -> send(message), () -> send(message), () -> send(message),
				() -> send(message), () -> send(message));

		assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200);
		assertPaidOnce(story);
		assertThat(jdbc.sql("select count(*) from integration_events where external_id = ? and direction = 'IN'")
			.param(Story.JSON.readTree(message.body()).get("id").stringValue())
			.query(Long.class)
			.single()).isEqualTo(1);
	}

	/** Five different messages about one unwanted payment. Stripe sees the same request, so it pays back once. */
	@Test
	void fiveMessagesAboutMoneyWeMustNotKeep() throws Exception {
		Story story = new Story(port).issued().signed(docusign);
		long payment = story.pressPay();
		ok(story.withdraw(1));
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		stripe.beforeAnswer(meet(5));
		Callable<HttpResponse<String>> message = () -> send(stripe.paid(FakeStripe.sessionOf(payment)));

		List<HttpResponse<String>> answers = together(message, message, message, message, message);

		assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200);
		assertThat(events(story, "PAYMENT_SENT_BACK")).isEqualTo(1);
		assertThat(story.status()).isEqualTo("WITHDRAWN");
	}

	/** The customer pays while the broker withdraws. Stripe decides who was first, and both sides agree with it. */
	@Test
	void aPaymentThatArrivesWhileTheBrokerWithdraws() throws Exception {
		Story story = new Story(port).issued().signed(docusign);
		long payment = story.pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		SignedMessage message = stripe.paid(FakeStripe.sessionOf(payment));
		stripe.beforeAnswer(meet(2));

		List<HttpResponse<String>> answers = together(() -> send(message), () -> story.withdraw(1));

		assertThat(answers.get(0).statusCode()).isEqualTo(200);
		error(answers.get(1), 409, "POLICY_ALREADY_PAID");
		assertPaidOnce(story);
	}

	/** Pay waits until the page is closed. After that, the withdrawal and a new page exclude each other. */
	@Test
	void payingAndWithdrawingAtOnceNeverLeavesAnOpenPageOnAWithdrawnPolicy() throws Exception {
		Story story = new Story(port).issued().signed(docusign);
		story.pressPay();
		stripe.beforeAnswer(slowUntilAnotherOneArrives(story));

		List<HttpResponse<String>> answers = together(() -> story.withdraw(1), () -> story.pay(story.customer));

		JsonNode page = story.page();
		if (answers.get(0).statusCode() == 200) {
			assertThat(page.get("status").stringValue()).isEqualTo("WITHDRAWN");
			assertThat(page.get("payments")).extracting(row -> row.get("status").stringValue())
				.doesNotContain("PENDING");
		}
		else {
			error(answers.get(0), 409, "NOT_POSSIBLE_NOW");
			assertThat(page.get("status").stringValue()).isEqualTo("AWAITING_PAYMENT");
			assertThat(page.get("account").get("inProgress").stringValue()).isEqualTo("7300.00");
		}
	}

	@Test
	void twoSignatureChecksAtOnceChargeOnce() throws Exception {
		Story story = new Story(port).issued("HIRED_AUTO");
		docusign.set(story.envelope(), State.Status.SIGNED);
		docusign.beforeAnswer(meet(2));

		List<HttpResponse<String>> answers = together(() -> story.refreshSignature(story.customer),
				() -> story.refreshSignature(story.broker));

		assertThat(ok(answers.get(0))).isEqualTo(ok(answers.get(1)));
		assertChargedOnce(story);
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void twoSignClicksUseOneEnvelope(boolean anOldOneWasCancelled) throws Exception {
		Story story = new Story(port).issued();
		if (anOldOneWasCancelled) {
			docusign.set(story.envelope(), State.Status.CANCELLED);
		}
		TestBrowser secondTab = new TestBrowser(story.customer);
		String path = "/api/documents/" + story.documentId + "/sign";
		CyclicBarrier both = new CyclicBarrier(2);
		docusign.beforeAnswer(action -> {
			if (action.equals("send")) {
				await(both);
			}
		});

		List<HttpResponse<String>> answers = together(() -> story.customer.post(path, null),
				() -> secondTab.post(path, null));

		assertThat(ok(answers.get(0))).isEqualTo(ok(answers.get(1)));
	}

	@Test
	void twoPaperSignaturesAtOnceChargeOnce() throws Exception {
		Story story = new Story(port).issued("HIRED_AUTO");
		TestBrowser secondTab = new TestBrowser(story.broker);

		List<HttpResponse<String>> answers = atTheSameMoment(story.policyId, () -> story.signOnPaper(story.broker, 0),
				() -> story.signOnPaper(secondTab, 0));

		assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
		assertThat(answers).anySatisfy(answer -> error(answer, 409, "POLICY_CHANGED"));
		assertChargedOnce(story);
	}

	/** The same action sent twice, for example after a lost connection. Both get the answer of the first one. */
	@Test
	void theSamePaperSignatureTwiceAtOnceGivesTheSameAnswer() throws Exception {
		Story story = new Story(port).issued("HIRED_AUTO");
		TestBrowser secondTab = new TestBrowser(story.broker);
		String path = "/api/documents/" + story.documentId + "/paper-signature";
		String[] key = Story.key();

		List<HttpResponse<String>> answers = atTheSameMoment(story.policyId,
				() -> story.broker.post(path, change(0), key), () -> secondTab.post(path, change(0), key));

		assertThat(ok(answers.get(0))).isEqualTo(ok(answers.get(1)));
		assertChargedOnce(story);
	}

	@Test
	void theSameWithdrawalTwiceAtOnceGivesTheSameAnswer() throws Exception {
		Story story = new Story(port).issued().signed(docusign);
		story.pressPay();
		TestBrowser secondTab = new TestBrowser(story.broker);
		String path = "/api/policies/" + story.policyId + "/withdraw";
		String[] key = Story.key();
		stripe.beforeAnswer(slowUntilAnotherOneArrives(story));

		List<HttpResponse<String>> answers = together(() -> story.broker.post(path, change(1), key),
				() -> secondTab.post(path, change(1), key));

		assertThat(ok(answers.get(0))).isEqualTo(ok(answers.get(1)));
		assertThat(events(story, "WITHDRAWN")).isEqualTo(1);
		assertThat(events(story, "PAYMENT_CLOSED")).isEqualTo(1);
	}

	/** The first call takes until a second request about the policy's payment page has arrived and waits. */
	private Consumer<String> slowUntilAnotherOneArrives(Story story) {
		AtomicBoolean first = new AtomicBoolean(true);
		return action -> {
			if (first.compareAndSet(true, false)) {
				Instant deadline = Instant.now().plusSeconds(20);
				while (!oneAtATime.someoneIsWaiting(story.policyId)) {
					assertThat(Instant.now()).as("a second request should be waiting").isBefore(deadline);
					Thread.onSpinWait();
				}
			}
		};
	}

	/** Each waits until all of them are inside a call. After that, calls go through. */
	private static Consumer<String> meet(int count) {
		CountDownLatch all = new CountDownLatch(count);
		return action -> {
			all.countDown();
			await(all);
		};
	}

	@SafeVarargs
	private List<HttpResponse<String>> together(Callable<HttpResponse<String>>... actions) throws Exception {
		List<Future<HttpResponse<String>>> started = new ArrayList<>();
		for (Callable<HttpResponse<String>> action : actions) {
			started.add(people.submit(action));
		}
		return results(started);
	}

	/** Locks the policy, waits until both requests are blocked by it, and lets them go. */
	private List<HttpResponse<String>> atTheSameMoment(long policyId, Callable<HttpResponse<String>> one,
			Callable<HttpResponse<String>> two) throws Exception {
		List<Future<HttpResponse<String>>> started = transaction.execute(status -> {
			jdbc.sql("select id from policies where id = ? for no key update").param(policyId).query(Long.class).single();
			List<Future<HttpResponse<String>>> both = List.of(people.submit(one), people.submit(two));
			waitUntilBlocked(jdbc, 2);
			return both;
		});
		return results(started);
	}

	private static List<HttpResponse<String>> results(List<Future<HttpResponse<String>>> started) throws Exception {
		List<HttpResponse<String>> answers = new ArrayList<>();
		for (Future<HttpResponse<String>> future : started) {
			answers.add(future.get(30, TimeUnit.SECONDS));
		}
		return answers;
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(20, TimeUnit.SECONDS)).as("the others should have arrived").isTrue();
		}
		catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(20, TimeUnit.SECONDS);
		}
		catch (InterruptedException | BrokenBarrierException | TimeoutException e) {
			throw new IllegalStateException(e);
		}
	}

	private HttpResponse<String> send(SignedMessage message) {
		return new TestBrowser(port).post("/api/webhooks/stripe", message.body(), "Stripe-Signature",
				message.signature());
	}

	private void assertPaidOnce(Story story) {
		JsonNode page = story.page();
		assertThat(page.get("status").stringValue()).isEqualTo("ACTIVE");
		assertThat(page.get("version").longValue()).isEqualTo(2);
		assertThat(page.get("payments")).extracting(row -> row.get("status").stringValue()).containsExactly("SUCCEEDED");
		assertThat(page.get("account").toString())
			.isEqualTo("{\"amountDue\":\"0.00\",\"credit\":\"0.00\",\"inProgress\":\"0.00\",\"tooSmallToPay\":false}");
		assertThat(events(story, "PAID")).isEqualTo(1);
	}

	private void assertChargedOnce(Story story) {
		JsonNode page = story.page();
		assertThat(page.get("openLines")).hasSize(2);
		assertThat(page.get("account").get("amountDue").stringValue()).isEqualTo("9125.00");
		assertThat(page.get("version").longValue()).isEqualTo(1);
	}

	private long events(Story story, String type) {
		return jdbc.sql("select count(*) from policy_events where policy_id = ? and type = ?")
			.params(story.policyId, type)
			.query(Long.class)
			.single();
	}

}
