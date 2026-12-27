package com.policytrace.fake;

import static com.policytrace.Story.created;
import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import com.policytrace.IntegrationTest;
import com.policytrace.Story;

/** The version of the app that the browser tests use: the whole story, only by pressing buttons. */
@IntegrationTest
@Import(FakePages.class)
class FakePagesTest {

	@LocalServerPort
	int port;

	@Autowired
	FakeDocusign docusign;

	@Test
	void signDeclineACardAndPay() {
		Story story = new Story(port).issued("HIRED_AUTO");

		String signing = "/api/fake/docusign/" + story.envelope();
		assertThat(story.customer.get(signing).body()).contains("FAKE DOCUSIGN", ">Sign<", ">Decline<",
				">Finish later<");
		expectReturnTo(story.customer.post(signing + "/later", null), "/documents/" + story.documentId + "/signed");
		assertThat(ok(story.refreshSignature(story.customer)).get("status").stringValue()).isEqualTo("PENDING");
		expectReturnTo(story.customer.post(signing + "/sign", null), "/documents/" + story.documentId + "/signed");
		assertThat(ok(story.refreshSignature(story.customer)).get("status").stringValue()).isEqualTo("SIGNED");

		JsonNode link = created(story.pay(story.customer));
		String payment = "/payments/" + link.get("id");
		String page = URI.create(link.get("url").stringValue()).getPath();
		assertThat(story.customer.get(page).body()).contains("FAKE STRIPE", "$9125.00", ">Pay<", ">Decline card<",
				">Go back<");
		expectReturnTo(story.customer.post(page + "/back", null), payment);
		assertThat(story.customer.post(page + "/decline", null).body()).contains("Your card was declined.", ">Pay<");
		assertThat(story.page().get("payments").get(0).get("status").stringValue()).isEqualTo("FAILED");
		expectReturnTo(story.customer.post(page + "/pay", null), payment);

		assertThat(story.status()).as("our webhook got the signed message").isEqualTo("ACTIVE");
		assertThat(story.customer.get(page).body()).contains("This page is closed.");
	}

	@Test
	void payWithTheOtherCard() {
		Story story = new Story(port).issued().signed(docusign);
		String page = URI.create(created(story.pay(story.customer)).get("url").stringValue()).getPath();

		assertThat(story.customer.get(page).body()).contains(">Pay with Mastercard<");
		story.customer.post(page + "/pay-with-mastercard", null);

		JsonNode payment = story.page().get("payments").get(0);
		assertThat(payment.get("cardBrand").stringValue() + " " + payment.get("cardLast4").stringValue())
			.isEqualTo("mastercard 4444");
	}

	@Test
	void declineToSign() {
		Story story = new Story(port).issued();

		story.customer.post("/api/fake/docusign/" + story.envelope() + "/decline", null);

		assertThat(ok(story.refreshSignature(story.customer)).get("status").stringValue()).isEqualTo("DECLINED");
	}

	private static void expectReturnTo(HttpResponse<String> response, String path) {
		assertThat(response.statusCode()).isEqualTo(303);
		assertThat(response.headers().firstValue("Location")).hasValue("http://localhost:5173" + path);
	}

}
