package com.policytrace.refund;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import tools.jackson.databind.JsonNode;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.policytrace.BusinessClock;
import com.policytrace.Story;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakeStripe;
import com.policytrace.fake.FakeStripe.SignedMessage;
import com.policytrace.ledger.EntryType;
import com.policytrace.ledger.Ledger;
import com.policytrace.policy.Policies;
import com.policytrace.policy.Settlement;
import com.policytrace.pricing.Charge;
import com.policytrace.pricing.DateCorrection;
import com.policytrace.pricing.Proration;
import com.policytrace.pricing.Term;
import com.policytrace.signing.SigningGateway.Signer;

/**
 * The policy of SPEC 4.6: a main cover of $3,650.00 a year, paid with a Visa card, in a term of 365 days. Days are
 * counted from its start, because the real dates move with today. SPEC's Jun 15 is day 165 and Oct 1 is day 273.
 *
 * <p>Adding and correcting coverage writes the rows directly, with {@link Settlement} around them, exactly like the
 * contract asks of every change.
 */
public class RefundStory extends Story {

	public static final int JUN_8 = 158;

	public static final int JUN_15 = 165;

	public static final int OCT_1 = 273;

	public final LocalDate start = startOf365Days();

	public final Term term = Term.oneYearFrom(start);

	public final FakeStripe stripe;

	private final FakeDocusign docusign;

	private final JdbcClient jdbc;

	private final Ledger ledger;

	private final Settlement settlement;

	private final Policies policies;

	private final RefundViews views;

	private final TransactionTemplate transaction;

	private final int port;

	public RefundStory(int port, ApplicationContext app) {
		super(port, "Maple Street Diner", "250000.00");
		this.port = port;
		stripe = app.getBean(FakeStripe.class);
		docusign = app.getBean(FakeDocusign.class);
		jdbc = app.getBean(JdbcClient.class);
		ledger = app.getBean(Ledger.class);
		settlement = app.getBean(Settlement.class);
		policies = app.getBean(Policies.class);
		views = app.getBean(RefundViews.class);
		transaction = app.getBean(TransactionTemplate.class);
		newPolicy();
	}

	/** Another policy of the same customer. The story goes on with this one. */
	public final void newPolicy() {
		issued(start).signed(docusign).paid(stripe);
	}

	private static LocalDate startOf365Days() {
		LocalDate today = new BusinessClock().today();
		return IntStream.rangeClosed(-300, 90)
			.mapToObj(today::plusDays)
			.filter(day -> Term.oneYearFrom(day).days() == 365)
			.findFirst()
			.orElseThrow();
	}

	public LocalDate day(int number) {
		return start.plusDays(number);
	}

	/** @return our id of the payment */
	public long payWith(String card) {
		long payment = pressPay();
		stripe.customerPays(FakeStripe.sessionOf(payment), card);
		assertThat(payment(payment).get("status").stringValue()).isEqualTo("SUCCEEDED");
		return payment;
	}

	// Changes to charges

	/** The $1,825.00 add-on, signed and charged but not paid. @return the id of the coverage */
	public long addHiredAuto(int day) {
		return addCoverage("HIRED_AUTO", "Hired and non-owned auto", "1825.00", day);
	}

	public long addCoverage(String code, String name, String yearlyPrice, int day) {
		return change("COVERAGE_ADDED", "customer_id = " + customerId, event -> {
			long coverage = insert("insert into coverages (policy_id, code, name, annual_price, status) values (?, ?, ?, ?, 'CONFIRMED')",
					policyId, code, name, new BigDecimal(yearlyPrice));
			ledger.post(policyId, version(coverage, day(day)), event, EntryType.ENDORSEMENT,
					Charge.charge(Proration.of(new BigDecimal(yearlyPrice), term, day(day))), today());
			return coverage;
		});
	}

	public void correctDate(long coverage, int day) {
		change("DATE_CORRECTED", "role = 'BROKER'", event -> {
			BigDecimal price = jdbc.sql("select annual_price from coverages where id = ?")
				.param(coverage)
				.query(BigDecimal.class)
				.single();
			DateCorrection correction = DateCorrection.of(ledger.latestCharge(coverage).orElseThrow().charge(), price,
					term, day(day));
			ledger.correctDate(policyId, version(coverage, day(day)), event, correction, today());
			return null;
		});
	}

	/** The yearly price of the main cover becomes another one. The ledger has no method for that here yet. */
	public void correctMainPrice(String yearlyPrice) {
		change("PRICE_CORRECTED", "role = 'BROKER'", event -> {
			long coverage = jdbc.sql("select min(id) from coverages where policy_id = ?")
				.param(policyId)
				.query(Long.class)
				.single();
			ledger.reverse(policyId, ledger.latestCharge(coverage).orElseThrow().id(), event, today());
			jdbc.sql("update coverages set annual_price = ? where id = ?")
				.params(new BigDecimal(yearlyPrice), coverage)
				.update();
			Proration p = Proration.of(new BigDecimal(yearlyPrice), term, start);
			insert("""
					insert into ledger_entries (policy_id, coverage_version_id, event_id, type, amount, calculation,
						recorded_on, recorded_at)
					values (?, ?, ?, 'REBILL', ?, cast(? as jsonb), current_date, now())
					""", policyId, version(coverage, start), event, p.result(),
					JSON.writeValueAsString(JSON.createObjectNode()
						.put("kind", "PRORATION")
						.put("yearlyPrice", yearlyPrice)
						.put("days", p.days())
						.put("termDays", p.termDays())
						.put("from", p.from().toString())
						.put("to", p.to().toString())
						.put("unrounded", p.unrounded().toPlainString())
						.put("result", p.result().toPlainString())));
			return null;
		});
	}

	/** An add-on that the customer has opened at DocuSign but not signed. @return the envelope */
	public String addUnsignedCoverage() {
		String envelope = docusign.send("Endorsement", "<p>Endorsement</p>", new Signer("Test", email));
		change("COVERAGE_ADDED", "role = 'BROKER'", event -> {
			long coverage = insert("insert into coverages (policy_id, code, name, annual_price, status)"
					+ " values (?, 'LIQUOR_LIABILITY', 'Liquor liability', 1200.00, 'AWAITING_SIGNATURE')", policyId);
			version(coverage, day(JUN_15));
			long document = insert("insert into documents (policy_id, event_id, type, title, content, coverage_id)"
					+ " values (?, ?, 'ENDORSEMENT', 'Endorsement', '<p>Endorsement</p>', ?)", policyId, event, coverage);
			insert("insert into signatures (document_id, status, method, envelope_id) values (?, 'PENDING', 'DOCUSIGN', ?)",
					document, envelope);
			return null;
		});
		return envelope;
	}

	private interface Change<T> {

		T make(long event);

	}

	private <T> T change(String type, String author, Change<T> change) {
		return transaction.execute(status -> {
			policies.lock(policyId);
			long event = insert("insert into policy_events (policy_id, type, actor_id, recorded_on, recorded_at)"
					+ " values (?, ?, (select min(id) from users where " + author + "), current_date, now())", policyId, type);
			settlement.beforeChange(policyId, event);
			T result = change.make(event);
			settlement.afterChange(policyId, event);
			return result;
		});
	}

	private long version(long coverage, LocalDate effectiveDate) {
		return insert("""
				insert into coverage_versions (coverage_id, effective_date, recorded_on, recorded_at, recorded_by, replaces_id)
				values (?, ?, current_date, now(), (select min(id) from users),
					(select max(id) from coverage_versions where coverage_id = ?))
				""", coverage, effectiveDate, coverage);
	}

	private long insert(String sql, Object... params) {
		return jdbc.sql(sql + " returning id").params(params).query(Long.class).single();
	}

	private static LocalDate today() {
		return new BusinessClock().today();
	}

	// Cancelling and refunds

	public JsonNode preview(int day, String by) {
		return ok(broker.post("/api/policies/" + policyId + "/cancellation/preview",
				"{\"cancelledOn\":\"" + day(day) + "\",\"cancelledBy\":\"" + by + "\"}"));
	}

	public HttpResponse<String> tryToCancel(TestBrowser person, int day, String by, long version, String... key) {
		return person.post("/api/policies/" + policyId + "/cancellation", "{\"cancelledOn\":\"" + day(day)
				+ "\",\"cancelledBy\":\"" + by + "\",\"version\":" + version + ",\"reason\":\"Business closed.\"}", key);
	}

	/** @return the policy page */
	public JsonNode cancel(int day, String by) {
		return ok(tryToCancel(broker, day, by, version(), key()));
	}

	public HttpResponse<String> approveCredit() {
		return broker.post("/api/policies/" + policyId + "/credit-refund", "{\"version\":" + version() + "}", key());
	}

	/** As in our database, without asking Stripe. Newest first. */
	public List<RefundViews.View> refunds() {
		return views.of(policyId).refunds();
	}

	public RefundViews.View refund() {
		return refunds().getFirst();
	}

	/** Opens the newest refund, which asks Stripe. */
	public JsonNode openRefund() {
		return ok(customer.get("/api/refunds/" + refund().id()));
	}

	public JsonNode cards() {
		return ok(customer.get("/api/refunds/" + refund().id() + "/cards"));
	}

	public String cardId(String last4) {
		for (JsonNode card : cards().get("cards")) {
			if (card.get("last4").stringValue().equals(last4)) {
				return card.get("cardId").stringValue();
			}
		}
		throw new AssertionError("No card ending in " + last4);
	}

	public JsonNode confirm(String last4) {
		return ok(confirm(customer, "{\"cardId\":\"" + cardId(last4) + "\"}", key()));
	}

	public JsonNode confirmSplit() {
		return ok(confirm(customer, "{\"split\":true}", key()));
	}

	public HttpResponse<String> confirm(TestBrowser person, String body, String... key) {
		return person.post("/api/refunds/" + refund().id() + "/confirm", body, key);
	}

	public HttpResponse<String> retry(TestBrowser person, String... key) {
		return person.post("/api/refunds/" + refund().id() + "/retry", null, key);
	}

	/** Like Stripe: no login, no cookies, no CSRF token. */
	public HttpResponse<String> send(SignedMessage message) {
		return new TestBrowser(port).post("/api/webhooks/stripe", message.body(), "Stripe-Signature",
				message.signature());
	}

	// What is true now

	public String account() {
		JsonNode account = page().get("account");
		return "due " + account.get("amountDue").stringValue() + ", credit " + account.get("credit").stringValue()
				+ ", in progress " + account.get("inProgress").stringValue();
	}

	/** For example: SUCCEEDED 1242.00 [4242 SUCCEEDED 1242.00] */
	public String refundInWords() {
		RefundViews.View refund = refund();
		return refund.status() + " " + refund.amount() + " "
				+ refund.parts().stream().map(part -> part.cardLast4() + " " + part.status() + " " + part.amount()).toList();
	}

	/** Type and amount of every entry after the first ones. */
	public List<String> entriesAfter(int count) {
		return ledger.entries(policyId).stream().skip(count).map(entry -> entry.type() + " " + entry.amount()).toList();
	}

	public int entries() {
		return ledger.entries(policyId).size();
	}

	/** Type and author of each event about refunds, in order. */
	public List<String> refundEvents() {
		return jdbc.sql("""
				select e.type || ' ' || coalesce(e.actor_service, u.role) from policy_events e
				left join users u on u.id = e.actor_id
				where e.policy_id = ? and e.type like '%REFUND%' order by e.id
				""").param(policyId).query(String.class).list();
	}

}
