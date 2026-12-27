package com.policytrace.policy;

import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import com.policytrace.BusinessClock;
import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.fake.FakeDocusign;
import com.policytrace.fake.FakePages;
import com.policytrace.fake.FakeStripe;
import com.policytrace.pricing.Term;

/**
 * The broker's list shows every policy, so it needs a database where all policies were made by the app. The tests
 * of the ledger tables leave wrong rows behind on purpose. This class shares its app with FakePagesTest instead.
 */
@IntegrationTest
@Import(FakePages.class)
class PolicyListTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Autowired
	FakeStripe stripe;

	@Autowired
	EntityManagerFactory entityManagers;

	final LocalDate today = new BusinessClock().today();

	@Test
	void eachPersonGetsTheirOwnListNewestFirst() {
		Story one = new Story(port).issued();
		long older = one.policyId;
		one.issued();
		Story other = new Story(port).issued().signed(docusign);

		JsonNode own = ok(one.customer.get("/api/policies"));
		assertThat(own).extracting(row -> row.get("id").longValue()).containsExactly(one.policyId, older);

		JsonNode all = ok(one.broker.get("/api/policies"));
		assertThat(all).extracting(row -> row.get("id").longValue())
			.startsWith(other.policyId, one.policyId, older);
		assertThat(all.get(0).toString()).isEqualTo("{\"id\":" + other.policyId + ",\"number\":\""
				+ other.page().get("number").stringValue()
				+ "\",\"status\":\"AWAITING_PAYMENT\",\"customerName\":\"Maple Street Diner\",\"startDate\":\"" + today
				+ "\",\"endDate\":\"" + Term.oneYearFrom(today).end()
				+ "\",\"amountDue\":\"7300.00\",\"credit\":\"0.00\"}");
	}

	/** $0.00 would be misleading while nothing is paid. */
	@Test
	void theListShowsWhatIsUnpaidAlsoWhileAPageIsOpen() {
		Story story = new Story(port).issued("HIRED_AUTO").signed(docusign);
		assertThat(amountDueInList(story)).isEqualTo("9125.00");

		long payment = story.pressPay();
		assertThat(amountDueInList(story)).isEqualTo("9125.00");
		assertThat(story.page().get("account").toString()).as("the policy page keeps them apart")
			.isEqualTo("{\"amountDue\":\"0.00\",\"credit\":\"0.00\",\"inProgress\":\"9125.00\",\"tooSmallToPay\":false}");

		stripe.customerPays(FakeStripe.sessionOf(payment), FakeStripe.VISA);
		story.payment(payment);
		assertThat(amountDueInList(story)).isEqualTo("0.00");
	}

	/** The free database is far away, so the number of queries must not grow with the number of policies. */
	@Test
	void theListNeedsOneEntityQueryForAnyNumberOfPolicies() {
		Story story = new Story(port);
		new Story(port).issued();
		Statistics statistics = entityManagers.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		try {
			statistics.clear();
			assertThat(ok(story.broker.get("/api/policies")).size()).isGreaterThan(1);
			assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
		}
		finally {
			statistics.setStatisticsEnabled(false);
		}
	}

	private static String amountDueInList(Story story) {
		return ok(story.customer.get("/api/policies")).get(0).get("amountDue").stringValue();
	}

}
