package com.policytrace.payment;

import static com.policytrace.Story.error;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import com.policytrace.IntegrationTest;
import com.policytrace.fake.FakeStripe;
import com.policytrace.refund.RefundStory;

/** Stripe takes no payment under $0.50. */
@IntegrationTest
class SmallPaymentTest {

	@LocalServerPort
	int port;

	@Autowired
	ApplicationContext app;

	@Test
	void anAmountTooSmallForACardIsAddedToTheNextPayment() {
		RefundStory story = new RefundStory(port, app);
		long addOn = story.addCoverage("HIRED_AUTO", "Hired and non-owned auto", "10.95", 200);
		story.payWith(FakeStripe.VISA);
		story.correctDate(addOn, 199);
		assertThat(story.account()).isEqualTo("due 0.03, credit 0.00, in progress 0.00");

		assertThat(error(story.pay(story.customer), 409, "NOT_POSSIBLE_NOW"))
			.isEqualTo("$0.03 due, too small to pay by card. It is added to your next payment.");
		assertThat(story.account()).as("nothing is reserved").isEqualTo("due 0.03, credit 0.00, in progress 0.00");

		// 17 days at $0.03 are $0.51, and 16 more are due.
		story.correctDate(addOn, 183);
		long payment = story.payWith(FakeStripe.VISA);
		assertThat(new BigDecimal(story.payment(payment).get("amount").stringValue())).isEqualTo(new BigDecimal("0.51"));
	}

}
