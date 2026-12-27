package com.policytrace.demo;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static com.policytrace.demo.DemoTest.Calendar.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import tools.jackson.databind.JsonNode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.ChangeStory;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.fake.FakeStripe.SignedMessage;
import com.policytrace.integrationlog.IntegrationLog;
import com.policytrace.integrationlog.ServiceUnavailableException;

/** The six customers of SPEC 13, over real HTTP. */
@DemoTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DemoDataTest {

	static final List<String> TABLES = List.of("customers", "users", "policies", "coverages", "coverage_versions",
			"policy_events", "ledger_entries", "payments", "payment_lines", "refunds", "refund_lines", "refund_parts",
			"documents", "signatures", "idempotency_keys");

	static final String NOTHING_OPEN = "due 0.00, credit 0.00, in progress 0.00";

	@LocalServerPort
	int port;

	@Autowired
	FakeStripe stripe;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	DemoTest.Calendar calendar;

	@Autowired
	DemoData data;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transaction;

	TestBrowser broker;

	@BeforeEach
	void logIn() {
		broker = new TestBrowser(port);
		ok(broker.login(BROKER_EMAIL, BROKER_PASSWORD));
	}

	@AfterEach
	void everythingIsNormalAgain() {
		stripe.reset();
		calendar.goTo(TODAY);
	}

	/** It runs in the background, so this waits for it. */
	@Test
	@Order(1)
	void theFirstStartLoadsTheData() throws Exception {
		for (int i = 0; i < 300 && ok(broker.get("/api/policies")).isEmpty(); i++) {
			Thread.sleep(100);
		}

		assertTheSixStories();
		assertThat(jdbc.sql("select direction || ' ' || result || ' ' || action from integration_events")
			.query(String.class)
			.list()).hasSize(10).containsOnly("OUT OK payDemo", "OUT OK refundDemo");

		data.loadIfEmpty();
		assertThat(stripe.demoPayments()).as("a restart loads nothing").hasSize(9);
	}

	/** Every payment, refund and signature is marked, and has the date of the story. */
	@Test
	void whatIsSimulatedSaysSo() {
		reset();

		JsonNode rosewood = policy("Rosewood Bakery");
		assertThat(rosewood.get("payments")).hasSize(2).allSatisfy(payment -> {
			assertThat(payment.get("demo").booleanValue()).isTrue();
			assertThat(text(payment, "createdAt")).isEqualTo(text(payment, "completedAt"));
		});
		assertThat(text(rosewood.get("payments").get(0), "completedAt")).isEqualTo("2026-12-05T20:00:00Z");
		assertThat(rosewood.get("documents")).hasSize(2)
			.allSatisfy(document -> assertThat(document.get("signature").toString())
				.contains("\"status\":\"SIGNED\",\"method\":\"DEMO\""));
		JsonNode refund = policy("Sunny Side Bakery").get("refunds").get(0);
		assertThat(text(refund, "createdAt") + " " + text(refund, "completedAt") + " " + refund.get("demo"))
			.isEqualTo("2026-12-12T20:00:00Z 2026-12-13T20:00:00Z true");
		assertThat(statement(rosewood).get(1).get("demo").booleanValue()).isTrue();
		assertThat(text(statement(rosewood).get(1), "stripeId")).startsWith("pi_fake_demo_");

		JsonNode maple = policy("Maple Street Diner");
		assertThat(maple.get("documents").get(0).get("signature").toString()).contains("PENDING", "DOCUSIGN");
	}

	@Test
	void theDebriefGivesThirtyFiveDollarsDue() {
		reset();

		JsonNode corrected = correctAuto(policy("Rosewood Bakery"), TODAY.minusDays(28));

		assertThat(ChangeStory.account(corrected)).isEqualTo("due 35.00, credit 0.00, in progress 0.00");
		assertThat(corrected.get("openLines")).extracting(line -> text(line, "formula"))
			.containsExactly("$1,825.00 x 200 / 365 days = $1,000.00", "$1,825.00 x 207 / 365 days = $1,035.00");
	}

	/** SPEC 9: the $35.00 are paid on the page, and the credit of Corner Flowers goes back to the card. */
	@Test
	void theComparisonWithStripeShowsNoDifference() {
		reset();
		assertThat(compared()).isEqualTo("""
				{"count":9,"ours":"19105.55","stripe":"19105.55","difference":"0.00"} \
				{"count":1,"ours":"1242.00","stripe":"1242.00","difference":"0.00"} 0""");
		assertThat(ok(broker.get("/api/reconciliation")).get("rows")).hasSize(10)
			.allSatisfy(row -> assertThat(row.get("demo").booleanValue()).isTrue())
			.extracting(row -> text(row, "date"))
			.isSortedAccordingTo(Comparator.reverseOrder())
			.contains("2026-12-13T20:00:00Z");

		JsonNode rosewood = correctAuto(policy("Rosewood Bakery"), TODAY.minusDays(28));
		TestBrowser owner = new TestBrowser(port);
		ok(owner.login("owner@rosewoodbakery.example", POLICYHOLDER_PASSWORD));
		long payment = created(owner.post("/api/policies/" + rosewood.get("id") + "/payments", null, key())).get("id")
			.longValue();
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		assertThat(text(ok(owner.get("/api/payments/" + payment)), "status")).isEqualTo("SUCCEEDED");
		JsonNode corner = policy("Corner Flowers");
		confirm("owner@cornerflowers.example", ok(broker.post("/api/policies/" + corner.get("id") + "/credit-refund",
				"{\"version\":" + corner.get("version") + "}", key())), "4444");

		assertThat(compared()).isEqualTo("""
				{"count":10,"ours":"19140.55","stripe":"19140.55","difference":"0.00"} \
				{"count":2,"ours":"1267.00","stripe":"1267.00","difference":"0.00"} 0""");
		assertThat(jdbc.sql("select summary from integration_events order by id desc limit 1").query(String.class).single())
			.isEqualTo("Compared 10 payments and 2 refunds. Difference $0.00.");
	}

	private String compared() {
		JsonNode comparison = ok(broker.get("/api/reconciliation"));
		return comparison.get("payments") + " " + comparison.get("refunds") + " " + comparison.get("notMatching");
	}

	/** Its payment was made without our page, and a real refund still finds it. */
	@Test
	void theCreditOfCornerFlowersGoesBackToTheCard() {
		reset();
		JsonNode policy = policy("Corner Flowers");

		JsonNode approved = ok(broker.post("/api/policies/" + policy.get("id") + "/credit-refund",
				"{\"version\":" + policy.get("version") + "}", key()));
		JsonNode refund = confirm("owner@cornerflowers.example", approved, "4444");

		assertThat(text(refund, "status")).isEqualTo("SUCCEEDED");
		assertThat(refund.get("demo").booleanValue()).as("this one is made now").isFalse();
		assertThat(stripe.refunded(stripeId(policy, "Mastercard"))).isEqualByComparingTo("25.00");
		assertThat(stripe.refunded(stripeId(policy, "Visa"))).isEqualByComparingTo("0.00");
	}

	@Test
	void cancellingRosewoodSendsTheMoneyBackToTheCard() {
		reset();
		JsonNode policy = policy("Rosewood Bakery");

		JsonNode cancelled = ok(broker.post("/api/policies/" + policy.get("id") + "/cancellation",
				"{\"cancelledOn\":\"%s\",\"cancelledBy\":\"INSURER\",\"version\":%s,\"reason\":\"Test\"}"
					.formatted(TODAY, policy.get("version")),
				key()));
		JsonNode refund = confirm("owner@rosewoodbakery.example", cancelled, "4242");

		// 179 of 365 days: $1,790.00 of $3,650.00 and $895.00 of $1,825.00.
		assertThat(text(refund, "status") + " " + text(refund, "amount")).isEqualTo("SUCCEEDED 2685.00");
		assertThat(stripe.refunded(stripeId(policy, "Visa"))).isEqualByComparingTo("2685.00");
	}

	/** All but Harbor Books have a term with Feb 29, so their amounts are divided by 366. */
	@Test
	void aTermWithFeb29HasItsOwnAmounts() {
		calendar.goTo(LocalDate.of(2028, 1, 15));
		reset();

		assertThat(story("Rosewood Bakery")).containsExactly("ACTIVE 2027-07-12 to 2028-07-12", NOTHING_OPEN,
				"2027-07-12 PREMIUM 3650.00", "2027-07-12 Payment, Visa ending in 4242 -3650.00",
				"2027-12-25 ENDORSEMENT 997.27", "2027-12-25 Payment, Mastercard ending in 4444 -997.27");
		assertThat(story("Harbor Books")).containsExactly("ACTIVE 2027-02-14 to 2028-02-14", NOTHING_OPEN,
				"2027-02-14 PREMIUM 1825.00", "2027-02-14 Payment, Visa ending in 4242 -1825.00");
		assertThat(story("Maple Street Diner")).containsExactly("AWAITING_SIGNATURE 2028-01-15 to 2029-01-15",
				NOTHING_OPEN);
		assertThat(story("Juniper Cafe")).containsExactly("ACTIVE 2027-05-14 to 2028-05-14", NOTHING_OPEN,
				"2027-05-14 PREMIUM 3650.00", "2027-05-14 Payment, Visa ending in 4242 -3650.00",
				"2027-10-27 ENDORSEMENT 655.74", "2027-10-27 Payment, Visa ending in 4242 -655.74",
				"2027-11-16 REVERSAL -655.74", "2027-11-16 REBILL 678.69",
				"2027-11-17 Payment, Visa ending in 4242 -22.95");
		assertThat(story("Corner Flowers")).containsExactly("ACTIVE 2027-06-13 to 2028-06-13",
				"due 0.00, credit 24.93, in progress 0.00", "2027-06-13 PREMIUM 1825.00",
				"2027-06-13 Payment, Visa ending in 4242 -1825.00", "2027-11-26 ENDORSEMENT 997.27",
				"2027-11-26 Payment, Mastercard ending in 4444 -997.27", "2028-01-05 REVERSAL -997.27",
				"2028-01-05 REBILL 972.34");
		assertThat(story("Sunny Side Bakery")).containsExactly("CANCELLED 2027-04-02 to 2028-04-02", NOTHING_OPEN,
				"2027-04-02 PREMIUM 3650.00", "2027-04-02 PREMIUM 1825.00",
				"2027-04-02 Payment, Visa ending in 4242 -5475.00", "2028-01-01 CANCELLATION_CREDIT -917.49",
				"2028-01-01 CANCELLATION_CREDIT -458.74", "2028-01-01 EARLY_CANCELLATION_FEE 137.62",
				"2028-01-02 Refund, Visa ending in 4242 1238.61");

		assertThat(ChangeStory.account(correctAuto(policy("Rosewood Bakery"), LocalDate.of(2027, 12, 18))))
			.isEqualTo("due 34.90, credit 0.00, in progress 0.00");
	}

	/** Around the leap day. On 2027-09-03 a term should end on Feb 29, which none does. */
	@ParameterizedTest
	@ValueSource(strings = { "2027-03-01", "2027-09-03", "2028-01-30", "2028-02-28", "2028-02-29", "2028-03-01",
			"2028-12-31" })
	void theDataLoadsOnOtherDaysToo(LocalDate day) {
		calendar.goTo(day);

		reset();

		assertThat(ok(broker.get("/api/policies"))).extracting(row -> text(row, "status"))
			.containsExactly("CANCELLED", "ACTIVE", "ACTIVE", "AWAITING_SIGNATURE", "ACTIVE", "ACTIVE");
		assertThat(story("Rosewood Bakery")).contains(NOTHING_OPEN);
	}

	/** Like the live site today: people have signed, paid and corrected, a page is open, and they are logged in. */
	@Test
	void theResetReplacesWhatPeopleDid() {
		ChangeStory theirs = new ChangeStory(port, docusign, stripe);
		theirs.issued(TODAY.minusDays(30)).signed(docusign).paid(stripe);
		theirs.added(ChangeStory.AUTO, TODAY.minusDays(20).toString()).allPaid();
		ok(theirs.correctDate(ChangeStory.AUTO, theirs.version(), TODAY.minusDays(27).toString()));
		long payment = theirs.pressPay();
		String openPage = FakeStripe.sessionOf(payment);

		assertThat(theirs.broker.post("/api/demo/reset", null).statusCode()).isEqualTo(204);

		assertTheSixStories();
		assertThat(jdbc.sql("select min(id) from policies").query(Long.class).single()).isGreaterThan(theirs.policyId);
		assertThat(jdbc.sql("select min(id) from payments").query(Long.class).single()).isGreaterThan(payment);
		assertThat(text(ok(theirs.broker.get("/api/auth/me")), "role")).as("still logged in").isEqualTo("BROKER");
		error(theirs.customer.get("/api/auth/me"), 401, "UNAUTHENTICATED");
		error(theirs.customer.login(theirs.email, POLICYHOLDER_PASSWORD), 401, "BAD_CREDENTIALS");
		ok(theirs.customer.login("owner@harborbooks.example", POLICYHOLDER_PASSWORD));
		assertThat(ok(theirs.customer.get("/api/policies"))).hasSize(1);

		// Someone still pays on the old page at Stripe.
		stripe.customerPays(openPage, FakeStripe.VISA);
		SignedMessage late = stripe.paid(openPage);
		assertThat(new TestBrowser(port)
			.post("/api/webhooks/stripe", late.body(), "Stripe-Signature", late.signature())
			.statusCode()).isEqualTo(200);
		assertTheSixStories();
	}

	@Test
	void twoResetsInARow() {
		reset();
		List<String> numbers = numbers();
		reset();

		assertTheSixStories();
		assertThat(numbers()).hasSize(6).doesNotContainAnyElementsOf(numbers);
	}

	@Test
	void whenStripeFailsAtTheThirdPaymentNothingChanges() {
		reset();
		String before = everything();
		AtomicInteger payments = new AtomicInteger();
		stripe.beforeAnswer(action -> {
			if (action.equals("payDemo") && payments.incrementAndGet() == 3) {
				throw new ServiceUnavailableException(IntegrationLog.STRIPE, "No answer", null);
			}
		});

		error(broker.post("/api/demo/reset", null), 502, "STRIPE_UNAVAILABLE");

		assertThat(everything()).isEqualTo(before);
		stripe.reset();
		reset();
		assertTheSixStories();
	}

	/** Then Stripe and our ledger disagree about money, so nothing may be saved. */
	@Test
	void anotherAmountThanInTheLedgerStopsTheReset() {
		reset();
		String before = everything();
		stripe.takeTooMuch("0.01");

		error(broker.post("/api/demo/reset", null), 500, "INTERNAL_ERROR");

		assertThat(everything()).isEqualTo(before);
	}

	/** Stripe is still opening the page when the reset wants to replace everything. */
	@Test
	void aResetWhileSomeonePays() throws Exception {
		Story paying = new Story(port).issued(TODAY).signed(docusign);
		CountDownLatch opening = new CountDownLatch(1);
		CountDownLatch stripeIsDone = new CountDownLatch(1);
		stripe.beforeAnswer(action -> {
			if (action.equals("open")) {
				opening.countDown();
				await(stripeIsDone);
			}
			else if (action.equals("refundDemo")) {
				stripeIsDone.countDown();
			}
		});

		CompletableFuture<HttpResponse<String>> pay = CompletableFuture.supplyAsync(() -> paying.pay(paying.customer));
		await(opening);
		reset();

		assertThat(pay.get().statusCode()).as("finished before the reset").isEqualTo(201);
		error(paying.customer.get("/api/policies/" + paying.policyId), 401, "UNAUTHENTICATED");
		assertTheSixStories();
	}

	@Test
	void aResetWaitsForAChangeThatIsBeingSaved() throws Exception {
		reset();
		CountDownLatch saving = new CountDownLatch(1);
		CompletableFuture<Void> change = CompletableFuture
			.runAsync(() -> transaction.executeWithoutResult(status -> {
				jdbc.sql("update policies set version = version").update();
				saving.countDown();
				sleep(1500);
			}));
		await(saving);

		reset();

		assertThat(change).isCompleted();
		assertTheSixStories();
	}

	@Test
	void ofTwoResetsAtOnceOnlyOneRuns() throws Exception {
		CountDownLatch running = new CountDownLatch(1);
		CountDownLatch otherAnswered = new CountDownLatch(1);
		stripe.beforeAnswer(action -> {
			running.countDown();
			await(otherAnswered);
		});
		TestBrowser second = new TestBrowser(broker);

		CompletableFuture<HttpResponse<String>> first = CompletableFuture
			.supplyAsync(() -> broker.post("/api/demo/reset", null));
		await(running);
		String refused = error(second.post("/api/demo/reset", null), 409, "NOT_POSSIBLE_NOW");
		otherAnswered.countDown();

		assertThat(refused).startsWith("The demo data is being loaded right now.");
		assertThat(first.get().statusCode()).isEqualTo(204);
		assertTheSixStories();
	}

	/** On a new site, someone can be faster than the first load. Their work stays, and they stay logged in. */
	@Test
	void theFirstLoadStopsWhenSomeoneIssuedAPolicyMeanwhile() {
		transaction.executeWithoutResult(status -> {
			jdbc.sql("set local policytrace.demo_reset = 'on'").update();
			jdbc.sql("truncate policies cascade").update();
		});
		ChangeStory theirs = new ChangeStory(port, docusign, stripe);
		stripe.beforeAnswer(action -> {
			if (action.equals("refundDemo")) {
				theirs.issued(TODAY);
			}
		});

		data.loadIfEmpty();

		assertThat(numbers()).hasSize(1);
		assertThat(ok(theirs.customer.get("/api/policies"))).hasSize(1);
		stripe.reset();
		reset();
		assertTheSixStories();
	}

	/** The permission ends with the transaction of the reset. */
	@Test
	void afterAResetTheLedgerStillRefusesToBeEmptied() {
		long connection = connection();
		data.reset();
		assertThat(connection()).as("the pool gives a thread its last connection again").isEqualTo(connection);

		for (String sql : List.of("truncate ledger_entries cascade", "delete from ledger_entries",
				"update ledger_entries set amount = 1")) {
			assertThatThrownBy(() -> jdbc.sql(sql).update()).hasStackTraceContaining("Ledger entries are never changed");
		}
		assertTheSixStories();
	}

	private void reset() {
		assertThat(broker.post("/api/demo/reset", null).statusCode()).isEqualTo(204);
	}

	/** The amounts are those of the contract. */
	private void assertTheSixStories() {
		assertThat(numbers()).hasSize(6);
		assertThat(story("Rosewood Bakery")).containsExactly("ACTIVE 2026-06-23 to 2027-06-23", NOTHING_OPEN,
				"2026-06-23 PREMIUM 3650.00", "2026-06-23 Payment, Visa ending in 4242 -3650.00",
				"2026-12-05 ENDORSEMENT 1000.00", "2026-12-05 Payment, Mastercard ending in 4444 -1000.00");
		assertThat(story("Harbor Books")).containsExactly("ACTIVE 2026-01-25 to 2027-01-25", NOTHING_OPEN,
				"2026-01-25 PREMIUM 1825.00", "2026-01-25 Payment, Visa ending in 4242 -1825.00");
		assertThat(story("Maple Street Diner")).containsExactly("AWAITING_SIGNATURE 2026-12-26 to 2027-12-26",
				NOTHING_OPEN);
		assertThat(story("Juniper Cafe")).containsExactly("ACTIVE 2026-04-25 to 2027-04-25", NOTHING_OPEN,
				"2026-04-25 PREMIUM 3650.00", "2026-04-25 Payment, Visa ending in 4242 -3650.00",
				"2026-10-07 ENDORSEMENT 657.53", "2026-10-07 Payment, Visa ending in 4242 -657.53",
				"2026-10-27 REVERSAL -657.53", "2026-10-27 REBILL 680.55",
				"2026-10-28 Payment, Visa ending in 4242 -23.02");
		assertThat(story("Corner Flowers")).containsExactly("ACTIVE 2026-05-25 to 2027-05-25",
				"due 0.00, credit 25.00, in progress 0.00", "2026-05-25 PREMIUM 1825.00",
				"2026-05-25 Payment, Visa ending in 4242 -1825.00", "2026-11-06 ENDORSEMENT 1000.00",
				"2026-11-06 Payment, Mastercard ending in 4444 -1000.00", "2026-12-16 REVERSAL -1000.00",
				"2026-12-16 REBILL 975.00");
		assertThat(story("Sunny Side Bakery")).containsExactly("CANCELLED 2026-03-14 to 2027-03-14", NOTHING_OPEN,
				"2026-03-14 PREMIUM 3650.00", "2026-03-14 PREMIUM 1825.00",
				"2026-03-14 Payment, Visa ending in 4242 -5475.00", "2026-12-12 CANCELLATION_CREDIT -920.00",
				"2026-12-12 CANCELLATION_CREDIT -460.00", "2026-12-12 EARLY_CANCELLATION_FEE 138.00",
				"2026-12-13 Refund, Visa ending in 4242 1242.00");
		assertThat(coverageDates("Juniper Cafe")).containsExactly("2026-04-25", "2026-09-30");
		assertThat(coverageDates("Corner Flowers")).containsExactly("2026-05-25", "2026-11-11");
	}

	/** Status and term, what is open, and every line of the statement. */
	private List<String> story(String customer) {
		JsonNode policy = policy(customer);
		List<String> story = new ArrayList<>();
		story.add(text(policy, "status") + " " + text(policy, "startDate") + " to " + text(policy, "endDate"));
		story.add(ChangeStory.account(policy));
		for (JsonNode line : statement(policy)) {
			String what = line.get("type").isNull() ? text(line, "title") : text(line, "type");
			story.add(text(line, "date") + " " + what + " " + text(line, "amount"));
		}
		return story;
	}

	private List<String> coverageDates(String customer) {
		List<String> dates = new ArrayList<>();
		policy(customer).get("coverages").forEach(coverage -> dates.add(text(coverage, "effectiveDate")));
		return dates;
	}

	private JsonNode policy(String customer) {
		for (JsonNode row : ok(broker.get("/api/policies"))) {
			if (text(row, "customerName").equals(customer)) {
				return ok(broker.get("/api/policies/" + row.get("id")));
			}
		}
		throw new AssertionError("No policy of " + customer);
	}

	private JsonNode statement(JsonNode policy) {
		return ok(broker.get("/api/policies/" + policy.get("id") + "/statement")).get("lines");
	}

	private String stripeId(JsonNode policy, String card) {
		for (JsonNode line : statement(policy)) {
			if (text(line, "title").startsWith("Payment, " + card)) {
				return text(line, "stripeId");
			}
		}
		throw new AssertionError("No payment with " + card);
	}

	private JsonNode correctAuto(JsonNode policy, LocalDate date) {
		String path = "/api/coverages/" + policy.get("coverages").get(1).get("id") + "/corrections";
		return ok(broker.post(path, ChangeStory.dateBody(policy.get("version").longValue(), date.toString()), key()));
	}

	/** The customer chooses the card for the newest refund. */
	private JsonNode confirm(String email, JsonNode policy, String last4) {
		TestBrowser customer = new TestBrowser(port);
		ok(customer.login(email, POLICYHOLDER_PASSWORD));
		String path = "/api/refunds/" + policy.get("refunds").get(0).get("id");
		for (JsonNode card : ok(customer.get(path + "/cards")).get("cards")) {
			if (text(card, "last4").equals(last4)) {
				return ok(customer.post(path + "/confirm", "{\"cardId\":\"" + text(card, "cardId") + "\"}", key()));
			}
		}
		throw new AssertionError("No card ending in " + last4);
	}

	private List<String> numbers() {
		List<String> numbers = new ArrayList<>();
		ok(broker.get("/api/policies")).forEach(row -> numbers.add(text(row, "number")));
		return numbers;
	}

	/** Every row of every table except the integration log, which also keeps failed calls. */
	private String everything() {
		StringBuilder all = new StringBuilder();
		for (String table : TABLES) {
			all.append(jdbc.sql("select md5(coalesce(string_agg(t::text, '|' order by t::text), '')) from " + table + " t")
				.query(String.class)
				.single());
		}
		return all.toString();
	}

	private long connection() {
		return jdbc.sql("select pg_backend_pid()").query(Long.class).single();
	}

	private static String text(JsonNode node, String field) {
		return ChangeStory.text(node, field);
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
		}
		catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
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
