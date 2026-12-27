package com.policytrace.web;

import static com.policytrace.Story.ok;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import tools.jackson.databind.JsonNode;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import com.policytrace.IntegrationTest;
import com.policytrace.TestBrowser;
import com.policytrace.fake.FakePages;

/** The generated page about the API, for someone who is not logged in. With the fake pages, which it must not show. */
@IntegrationTest
@Import(FakePages.class)
class ApiDocsTest {

	@LocalServerPort
	int port;

	@Test
	void everyCallHasADescriptionAndNothingInternalIsShown() {
		JsonNode api = ok(new TestBrowser(port).get("/api/docs/openapi"));

		assertThat(api.get("paths").propertyNames()).hasSizeGreaterThan(30)
			.contains("/api/policies/{id}/history", "/api/ledger-entries/{id}/explanation", "/api/integration-events",
					"/api/reconciliation", "/api/reconciliation/check", "/api/demo/reset")
			.allMatch(path -> path.startsWith("/api/"))
			.noneMatch(path -> path.contains("fake") || path.contains("health") || path.contains("metrics"));
		api.get("paths").forEach(path -> path.forEach(call -> assertThat(call.path("summary").asString("")).isNotBlank()));
		assertThat(api.get("servers").toString()).isEqualTo("[{\"url\":\"/\"}]");
		assertThat(api.toString()).doesNotContain(IntegrationTest.BROKER_PASSWORD,
				IntegrationTest.POLICYHOLDER_PASSWORD, "sk_test", "localhost");
	}

	@Test
	void theAddressLeadsToThePage() {
		TestBrowser stranger = new TestBrowser(port);
		HttpResponse<String> answer = stranger.get("/api/docs");

		assertThat(answer.statusCode()).isEqualTo(302);
		String page = answer.headers().firstValue("Location").orElseThrow();
		assertThat(stranger.get(page).body()).contains("swagger-ui");
		assertThat(ok(stranger.get("/api/docs/openapi/swagger-config")).get("supportedSubmitMethods"))
			.as("only for reading")
			.isEmpty();
	}

}
