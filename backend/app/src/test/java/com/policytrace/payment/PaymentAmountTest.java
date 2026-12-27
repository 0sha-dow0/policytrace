package com.policytrace.payment;

import static com.policytrace.DatabaseLocks.waitUntilBlocked;
import static com.policytrace.Story.created;
import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.ledger.Ledger;
import com.policytrace.ledger.LedgerEntry;
import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.BusinessType;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.pricing.DateCorrection;
import com.policytrace.pricing.Proration;
import com.policytrace.pricing.Term;

/**
 * What we ask Stripe to charge is always the sum of exactly the lines we reserved, and neither can change after
 * that. The sums are added up by the database here, as a second opinion.
 */
@IntegrationTest
class PaymentAmountTest {

	private static final long FIRST_SEED = 20261226;

	private static final int POLICIES = 100;

	@LocalServerPort
	int port;

	@Autowired
	FakeStripe stripe;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	Ledger ledger;

	@Autowired
	PaymentRepository payments;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transaction;

	final LocalDate today = new BusinessClock().today();

	Random random;

	Story story;

	int paid;

	int nothingToPay;

	@Test
	void theAmountAtStripeIsTheSumOfTheReservedLines() {
		story = new Story(port);
		for (long seed = FIRST_SEED; seed < FIRST_SEED + POLICIES; seed++) {
			random = new Random(seed);
			try {
				issueAndSign();
				if (random.nextBoolean()) {
					// Otherwise the add-ons are paid for the whole year, and later changes only give credits.
					correctAnAddOn();
				}
				payEverything();
				// Later changes to the policy bring reversals and new charges, so the lines also go below zero.
				for (int changes = random.nextInt(6); changes > 0; changes--) {
					correctAnAddOn();
					payEverything();
				}
			}
			catch (AssertionError | RuntimeException problem) {
				throw new AssertionError("Seed " + seed + ", policy " + story.policyId + ": " + problem.getMessage(),
						problem);
			}
		}
		assertThat(paid).as("without second payments the test proves little").isGreaterThan(POLICIES + 20);
		assertThat(nothingToPay).as("and without credits too").isGreaterThan(20);
	}

	/** Pay waits for a change that is just being saved, and then includes it. */
	@Test
	void linesThatAreJustBeingSavedArePartOfThePayment() {
		random = new Random(FIRST_SEED);
		story = new Story(port).issued("HIRED_AUTO").signed(docusign);

		CompletableFuture<JsonNode> click = transaction.execute(status -> {
			correctAnAddOn();
			CompletableFuture<JsonNode> started = CompletableFuture
				.supplyAsync(() -> created(story.pay(story.customer)));
			waitUntilBlocked(jdbc, 1);
			return started;
		});

		long payment = click.join().get("id").longValue();
		assertThat(jdbc.sql("select count(*) from payment_lines where payment_id = ?")
			.param(payment)
			.query(Long.class)
			.single()).as("two charges, a reversal and the new charge").isEqualTo(4);
		assertThat(stripe.request(FakeStripe.sessionOf(payment)).amount()).isEqualTo(sumOfTheLines(payment))
			.isNotEqualTo("9125.00");
	}

	/** No code changes them. Even if some did by mistake, they would stay what they are. */
	@Test
	void theAmountAndTheLinesOfASavedPaymentCannotChange() {
		story = new Story(port).issued("HIRED_AUTO").signed(docusign);
		long payment = story.pressPay();

		transaction.executeWithoutResult(status -> {
			Payment saved = payments.findById(payment).orElseThrow();
			ReflectionTestUtils.setField(saved, "amount", new BigDecimal("1.00"));
			ReflectionTestUtils.setField(saved, "policyId", 1L);
			ReflectionTestUtils.setField(saved, "failureReason", "this one may change");
		});
		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			Payment saved = payments.findById(payment).orElseThrow();
			((Set<?>) ReflectionTestUtils.getField(saved, "lines")).clear();
		})).rootCause().hasMessageContaining("Immutable collection was modified");

		JsonNode row = story.page().get("payments").get(0);
		assertThat(row.get("reason").stringValue()).isEqualTo("this one may change");
		assertThat(row.get("amount").stringValue()).isEqualTo("9125.00");
		assertThat(sumOfTheLines(payment)).isEqualTo("9125.00");
	}

	private void issueAndSign() {
		jdbc.sql("update customers set annual_sales = ?, business_type = ? where id = ?")
			// From $1,000.00 to about $20 million, with odd cents.
			.params(BigDecimal.valueOf(100_000 + random.nextLong(2_000_000_000), 2), any(BusinessType.values()).name(),
					story.customerId)
			.update();
		List<String> addOns = new ArrayList<>();
		for (AddOn addOn : AddOn.values()) {
			if (random.nextBoolean()) {
				addOns.add(addOn.name());
			}
		}
		String request = story.policy(today.plusDays(90 - random.nextInt(454)), addOns.toArray(String[]::new))
			.replace("ONE_MILLION", any(CoverageLimit.values()).name());
		JsonNode page = created(story.broker.post("/api/policies", request, key()));
		story.policyId = page.get("id").longValue();
		story.documentId = page.get("documents").get(0).get("id").longValue();
		ok(story.signOnPaper(story.broker, 0));
	}

	/** Checks the payment when the page opens, when Pay is pressed again, after new lines, and when it is paid. */
	private void payEverything() {
		List<Long> open = ledger.openLines(story.policyId).stream().map(LedgerEntry::id).toList();
		if (ledger.summary(story.policyId).open().signum() <= 0) {
			error(story.pay(story.customer), 409, "NOT_POSSIBLE_NOW");
			nothingToPay++;
			return;
		}
		long payment = story.pressPay();
		check(payment, open);
		if (random.nextBoolean()) {
			assertThat(story.pressPay()).isEqualTo(payment);
			check(payment, open);
		}
		if (random.nextInt(4) == 0) {
			// The app closes the page before it changes anything. Even without that, the payment stays the same.
			correctAnAddOn();
			check(payment, open);
		}
		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		assertThat(story.payment(payment).get("status").stringValue()).isEqualTo("SUCCEEDED");
		check(payment, open);
		paid++;
	}

	private void check(long payment, List<Long> expectedLines) {
		assertThat(jdbc.sql("select ledger_entry_id from payment_lines where payment_id = ?")
			.param(payment)
			.query(Long.class)
			.list()).as("the reserved lines").containsExactlyInAnyOrderElementsOf(expectedLines);
		BigDecimal sum = sumOfTheLines(payment);
		assertThat(stripe.request(FakeStripe.sessionOf(payment)).amount()).as("the amount at Stripe").isEqualTo(sum);
		assertThat(jdbc.sql("select amount from payments where id = ?")
			.param(payment)
			.query(BigDecimal.class)
			.single()).as("our amount").isEqualTo(sum);
	}

	private BigDecimal sumOfTheLines(long payment) {
		return jdbc.sql("""
				select sum(e.amount) from payment_lines l join ledger_entries e on e.id = l.ledger_entry_id
				where l.payment_id = ?
				""").param(payment).query(BigDecimal.class).single();
	}

	/** Moves an add-on to a random day of the term, like the date corrections that come later. */
	private void correctAnAddOn() {
		List<Long> addOns = jdbc
			.sql("select id from coverages where policy_id = ? and code <> 'GENERAL_LIABILITY' order by id")
			.param(story.policyId)
			.query(Long.class)
			.list();
		if (addOns.isEmpty()) {
			return;
		}
		long coverage = addOns.get(random.nextInt(addOns.size()));
		LedgerEntry latest = ledger.latestCharge(coverage).orElseThrow();
		Proration before = (Proration) latest.calculation();
		Term term = Term.oneYearFrom(jdbc.sql("select start_date from policies where id = ?")
			.param(story.policyId)
			.query(LocalDate.class)
			.single());
		LocalDate newDate = term.start().plusDays(random.nextInt(term.days()));
		if (newDate.equals(before.from())) {
			return;
		}
		transaction.executeWithoutResult(status -> {
			long event = jdbc.sql("""
					insert into policy_events (policy_id, type, actor_id, recorded_on, recorded_at)
					values (?, 'DATE_CORRECTED', (select min(id) from users), current_date, now()) returning id
					""").param(story.policyId).query(Long.class).single();
			long version = jdbc.sql("""
					insert into coverage_versions (coverage_id, effective_date, recorded_on, recorded_at, recorded_by,
						replaces_id)
					values (?, ?, current_date, now(), (select min(id) from users),
						(select max(id) from coverage_versions where coverage_id = ?)) returning id
					""").params(coverage, newDate, coverage).query(Long.class).single();
			ledger.correctDate(story.policyId, version, event,
					DateCorrection.of(latest.charge(), before.yearlyPrice(), term, newDate), today);
		});
	}

	private <T> T any(T[] values) {
		return values[random.nextInt(values.length)];
	}

}
