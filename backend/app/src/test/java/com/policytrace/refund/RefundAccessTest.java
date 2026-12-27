package com.policytrace.refund;

import static com.policytrace.Story.error;
import static com.policytrace.Story.key;
import static com.policytrace.refund.RefundStory.OCT_1;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;

import com.policytrace.IntegrationTest;
import com.policytrace.Story;
import com.policytrace.TestBrowser;

/** Who may cancel, choose the card and see a refund. */
@IntegrationTest
class RefundAccessTest {

	static final List<String> BROKER_ONLY = List.of("POST /api/policies/{policy}/cancellation/preview",
			"POST /api/policies/{policy}/cancellation", "POST /api/policies/{policy}/credit-refund");

	static final List<String> POLICYHOLDER_ONLY = List.of("GET /api/refunds/{refund}/cards",
			"POST /api/refunds/{refund}/confirm");

	static final List<String> BOTH = List.of("GET /api/refunds/{refund}", "POST /api/refunds/{refund}/retry");

	@LocalServerPort
	int port;

	@Autowired
	ApplicationContext app;

	@Test
	void everyPathIsOnlyForThePeopleItIsFor() {
		RefundStory theirs = new RefundStory(port, app);
		theirs.cancel(OCT_1, "INSURER");
		Story someoneElse = new Story(port);

		for (String path : BROKER_ONLY) {
			error(call(theirs, theirs.customer, path), 403, "FORBIDDEN");
			error(call(null, theirs.broker, path), 404, "NOT_FOUND");
		}
		for (String path : POLICYHOLDER_ONLY) {
			error(call(theirs, theirs.broker, path), 403, "FORBIDDEN");
		}
		for (String path : Stream.concat(POLICYHOLDER_ONLY.stream(), BOTH.stream()).toList()) {
			HttpResponse<String> existing = call(theirs, someoneElse.customer, path);
			error(existing, 404, "NOT_FOUND");
			assertThat(existing.body()).as("nobody learns that it exists")
				.isEqualTo(call(null, someoneElse.customer, path).body());
		}
		for (String path : Stream.of(BROKER_ONLY, POLICYHOLDER_ONLY, BOTH).flatMap(List::stream).toList()) {
			TestBrowser stranger = new TestBrowser(port);
			stranger.get("/api/auth/me");
			error(call(theirs, stranger, path), 401, "UNAUTHENTICATED");
		}
		assertThat(theirs.refundInWords()).isEqualTo("WAITING_FOR_CARD 920.00 []");
		assertThat(Story.ok(theirs.broker.get("/api/refunds/" + theirs.refund().id())))
			.isEqualTo(Story.ok(theirs.customer.get("/api/refunds/" + theirs.refund().id())));
	}

	/** @param story whose records, or null for records that do not exist */
	private static HttpResponse<String> call(RefundStory story, TestBrowser person, String methodAndPath) {
		String path = methodAndPath.substring(methodAndPath.indexOf(' ') + 1)
			.replace("{policy}", story == null ? "999999" : String.valueOf(story.policyId))
			.replace("{refund}", story == null ? "999999" : String.valueOf(story.refund().id()));
		// Fits every path. Each reads only the fields it knows.
		String body = "{\"version\":0,\"reason\":\"Test\",\"cancelledOn\":\"2026-10-01\",\"cancelledBy\":\"INSURER\",\"cardId\":\"1\"}";
		return methodAndPath.startsWith("GET") ? person.get(path) : person.post(path, body, key());
	}

}
