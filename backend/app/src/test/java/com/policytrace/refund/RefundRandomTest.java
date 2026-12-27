package com.policytrace.refund;

import static com.policytrace.ChangeStory.text;
import static com.policytrace.Story.key;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.InJuly2026;
import com.policytrace.fake.FakeStripe;
import com.policytrace.fake.FakeStripe.SignedMessage;
import com.policytrace.payment.PaymentGateway.RefundState;

/**
 * Random lives of policies: charges, corrections, payments with three cards, refunds that work, fail or stay
 * pending, messages, stops, and cancelling. After every step, no payment has given back more than it brought in,
 * and the books agree with Stripe. The fake Stripe itself also refuses to give back too much, loudly.
 */
@InJuly2026
class RefundRandomTest {

	/** Policy 1 uses this seed, policy 2 the next one, and so on. To replay one policy, put its seed here. */
	private static final long FIRST_SEED = 20_261_226;

	private static final int POLICIES = 200;

	private static final String[] ADD_ONS = { RefundStory.AUTO, RefundStory.LIQUOR };

	private static final String[] CARDS = { FakeStripe.VISA, FakeStripe.MASTERCARD, "1881" };

	@LocalServerPort
	int port;

	@Autowired
	ApplicationContext app;

	@Autowired
	FakeStripe stripe;

	@Autowired
	JdbcClient jdbc;

	Random random;

	RefundStory story;

	/** Messages that we answered with an error. */
	List<SignedMessage> undelivered;

	int splits;

	int sentBack;

	int retried;

	int previewed;

	@AfterEach
	void stripeWorksAgain() {
		stripe.reset();
	}

	@Test
	void refundsNeverExceedPayments() {
		story = new RefundStory(port, app);
		for (long seed = FIRST_SEED; seed < FIRST_SEED + POLICIES; seed++) {
			random = new Random(seed);
			undelivered = new ArrayList<>();
			List<String> steps = new ArrayList<>();
			try {
				story.active();
				story.addHiredAuto(random.nextInt(365));
				pay();
				for (int left = 8 + random.nextInt(8); left > 0; left--) {
					steps.add(step());
					check();
				}
				finish();
				check();
			}
			catch (AssertionError | RuntimeException problem) {
				throw new AssertionError("Seed " + seed + " after " + steps + ": " + problem.getMessage(), problem);
			}
		}
		assertThat(List.of(sentBack > 100, retried > 20, splits > 5, previewed > 100))
			.as("%d refunds, %d sent again, %d splits, %d corrections: with few of them the test proves little", sentBack,
					retried, splits, previewed)
			.doesNotContain(false);
	}

	private String step() {
		stripe.refundsGo(part -> oneOf(RefundState.Status.values()));
		switch (random.nextInt(11)) {
			case 0 -> {
				String date = RefundStory.day(random.nextInt(365));
				if (answered(story.add(story.version(), RefundStory.LIQUOR, date)) != 201) {
					return "no add-on";
				}
				story.documentId = story.coverage(RefundStory.LIQUOR).get("documentId").longValue();
				// Refused while money is being sent. Then it stays unsigned, or is withdrawn by a cancellation.
				return "add " + answered(story.signOnPaper(story.broker, story.version()));
			}
			case 1 -> {
				String code = story.coverage(RefundStory.LIQUOR) == null ? RefundStory.AUTO : oneOf(ADD_ONS);
				String date = RefundStory.day(random.nextInt(365));
				return "correct date " + asPreviewed(story.previewDate(code, date),
						() -> story.correctDate(code, story.version(), date));
			}
			case 2 -> {
				String sales = (200 + random.nextInt(100)) + "000.00";
				return "correct price " + asPreviewed(story.previewPrice("annualSales", sales),
						() -> story.correctPrice(story.version(), "annualSales", sales));
			}
			case 3 -> {
				return pay();
			}
			case 4 -> {
				return "approve " + answered(story.approveCredit());
			}
			case 5 -> {
				int day = random.nextBoolean() ? 0 : random.nextInt(366);
				return "cancel " + answered(story.tryToCancel(story.broker, day,
						random.nextBoolean() ? "INSURER" : "CUSTOMER", story.version(), key()));
			}
			case 6 -> {
				return changeAtStripe();
			}
			default -> {
				return sendBack();
			}
		}
	}

	/** The steps in the preview add up to what the account says after the real correction. */
	private int asPreviewed(HttpResponse<String> preview, Supplier<HttpResponse<String>> correction) {
		int answer = answered(correction.get());
		assertThat(preview.statusCode()).as("the preview refuses the same").isEqualTo(answer);
		if (answer == 200) {
			previewed++;
			JsonNode steps = RefundStory.JSON.readTree(preview.body());
			BigDecimal after = new BigDecimal(text(steps, "amountDueAfter")).subtract(new BigDecimal(text(steps, "creditAfter")));
			assertThat(CorrectionSettlesEverythingTest.sumOfSteps(steps)).as("the steps in the preview")
				.isEqualByComparingTo(after)
				.isEqualByComparingTo(text(story.statement(), "balance"));
		}
		return answer;
	}

	private String pay() {
		HttpResponse<String> link = story.pay(story.customer);
		if (link.statusCode() != 201) {
			return "nothing to pay";
		}
		long payment = RefundStory.JSON.readTree(link.body()).get("id").longValue();
		stripe.customerPays(FakeStripe.sessionOf(payment), oneOf(CARDS));
		story.payment(payment);
		return "pay";
	}

	/** Chooses a card, or the split, or sends failed parts again. Sometimes the server stops in between. */
	private String sendBack() {
		if (story.refunds().isEmpty()) {
			return "no refund";
		}
		boolean stops = random.nextInt(4) == 0;
		if (stops) {
			stripe.beforeAnswer(action -> {
				throw new IllegalStateException("The server stopped");
			});
		}
		String done;
		if (story.refund().status() == RefundStatus.WAITING_FOR_CARD) {
			JsonNode cards = story.cards();
			boolean split = !cards.get("split").isNull();
			JsonNode card = cards.get("cards").get(random.nextInt(cards.get("cards").size()));
			splits += split ? 1 : 0;
			HttpResponse<String> answer = story.confirm(story.customer,
					split ? "{\"split\":true}" : "{\"cardId\":\"" + card.get("cardId").stringValue() + "\"}", key());
			done = "confirm " + (stops ? answer.statusCode() : answered(answer));
		}
		else {
			HttpResponse<String> answer = story.retry(random.nextBoolean() ? story.customer : story.broker, key());
			retried += answer.statusCode() == 200 ? 1 : 0;
			done = "retry " + (stops ? answer.statusCode() : answered(answer));
		}
		stripe.beforeAnswer(action -> {
		});
		return done;
	}

	/** A refund at Stripe goes on, or fails late, and Stripe tells us. */
	private String changeAtStripe() {
		List<String> refunds = refundsAtStripe();
		if (refunds.isEmpty()) {
			return "nothing at Stripe";
		}
		String refund = oneOf(refunds.toArray(String[]::new));
		if (stripe.checkRefund(refund).status() != RefundState.Status.FAILED) {
			stripe.refundGoes(refund, random.nextBoolean() ? RefundState.Status.SUCCEEDED : RefundState.Status.FAILED);
		}
		undelivered.add(stripe.refundChanged(refund));
		return deliver();
	}

	/** Like Stripe, sends a message again later when we did not answer 200. */
	private String deliver() {
		undelivered.removeIf(message -> story.send(message).statusCode() == 200);
		return "message, " + undelivered.size() + " undelivered";
	}

	/** Everything works again. Whatever is under way comes to an end, and then our books and Stripe's are the same. */
	private void finish() {
		stripe.reset();
		for (int round = 0; round < 4; round++) {
			for (String refund : refundsAtStripe()) {
				if (stripe.checkRefund(refund).status() == RefundState.Status.PROCESSING) {
					stripe.refundGoes(refund, RefundState.Status.SUCCEEDED);
				}
			}
			for (RefundViews.View refund : story.refunds()) {
				story.customer.get("/api/refunds/" + refund.id());
				story.customer.post("/api/refunds/" + refund.id() + "/retry", null, key());
			}
			if (!story.refunds().isEmpty() && story.refund().status() == RefundStatus.WAITING_FOR_CARD) {
				sendBack();
			}
			deliver();
		}
		assertThat(undelivered).isEmpty();
		assertThat(story.refunds()).extracting(RefundViews.View::status)
			.doesNotContain(RefundStatus.PROCESSING);
		for (long payment : payments()) {
			assertThat(succeeded(payment)).as("our books and Stripe's for payment %d", payment)
				.isEqualByComparingTo(stripe.refunded(payment));
		}
		sentBack += (int) story.refunds().stream().filter(refund -> refund.status() == RefundStatus.SUCCEEDED).count();
	}

	private void check() {
		for (long payment : payments()) {
			BigDecimal paid = number("select amount from payments where id = ?", payment);
			assertThat(stripe.refunded(payment)).as("back to payment %d", payment).isLessThanOrEqualTo(paid);
			assertThat(number("select coalesce(sum(amount), 0) from refund_parts where status <> 'FAILED' and payment_id = ?",
					payment))
				.as("planned for payment %d", payment)
				.isLessThanOrEqualTo(paid);
			if (undelivered.isEmpty()) {
				assertThat(succeeded(payment)).as("returned, says our book, for payment %d", payment)
					.isLessThanOrEqualTo(stripe.refunded(payment));
			}
		}
		assertThat(number("select count(*) from refunds r where policy_id = ? and amount <> "
				+ "(select -sum(e.amount) from refund_lines l join ledger_entries e on e.id = l.ledger_entry_id where l.refund_id = r.id)",
				story.policyId)).as("refunds that are not minus the sum of their lines").isZero();
		assertThat(number("select count(*) from refunds r where policy_id = ? and status in ('PROCESSING', 'SUCCEEDED', 'FAILED') "
				+ "and amount <> (select sum(p.amount) from refund_parts p where p.refund_id = r.id)", story.policyId))
			.as("refunds that are not the sum of their parts")
			.isZero();
		// Also fails when the balance does not match the lines.
		story.page();
	}

	private BigDecimal succeeded(long payment) {
		return number("select coalesce(sum(amount), 0) from refund_parts where status = 'SUCCEEDED' and payment_id = ?",
				payment);
	}

	private List<String> refundsAtStripe() {
		return payments().stream().flatMap(payment -> stripe.refundsOf(payment).stream()).toList();
	}

	private List<Long> payments() {
		return jdbc.sql("select id from payments where policy_id = ? and status = 'SUCCEEDED' order by id")
			.param(story.policyId)
			.query(Long.class)
			.list();
	}

	private BigDecimal number(String sql, long id) {
		return jdbc.sql(sql).param(id).query(BigDecimal.class).single();
	}

	/** Refusing is fine, an error on our side is not. */
	private static int answered(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isLessThan(500);
		return response.statusCode();
	}

	private <T> T oneOf(T[] values) {
		return values[random.nextInt(values.length)];
	}

}
