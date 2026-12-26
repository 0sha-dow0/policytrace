package com.policytrace.health;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.testcontainers.postgresql.PostgreSQLContainer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import com.policytrace.IntegrationTest;
import com.policytrace.TestBrowser;

/** Breaks the database for real. The profile gives it its own app and container, so no other test notices. */
@IntegrationTest
@ActiveProfiles("own-database")
@DirtiesContext
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DatabaseDownTest {

	static final Duration LIMIT = Duration.ofSeconds(10);

	@Autowired
	PostgreSQLContainer postgres;

	@LocalServerPort
	int port;

	/** The worst case: connections stay open, but nothing answers. */
	@Test
	@Order(1)
	void aDatabaseThatHangsIsReportedInTimeAndRecovers() {
		TestBrowser browser = new TestBrowser(port);
		assertThat(browser.head("/api/health").statusCode()).isEqualTo(200);

		postgres.getDockerClient().pauseContainerCmd(postgres.getContainerId()).exec();
		try {
			// Straight after a good check, the pool hands out the same connection without testing it.
			expectDown(browser);
			expectDown(browser);

			HttpResponse<String> login = inTime(() -> browser.login(BROKER_EMAIL, BROKER_PASSWORD));
			assertThat(login.statusCode()).as("a right password is not called wrong").isEqualTo(500);
			assertThat(login.body()).contains("\"code\":\"INTERNAL_ERROR\"");
		}
		finally {
			postgres.getDockerClient().unpauseContainerCmd(postgres.getContainerId()).exec();
		}

		assertThat(browser.get("/api/health").statusCode()).as("back without a restart").isEqualTo(200);
		assertThat(browser.login(BROKER_EMAIL, BROKER_PASSWORD).statusCode()).isEqualTo(200);
	}

	@Test
	@Order(2)
	void aDatabaseThatIsGoneIsReportedInTime() {
		TestBrowser browser = new TestBrowser(port);
		postgres.stop();

		expectDown(browser);
		assertThat(inTime(() -> browser.head("/api/health")).statusCode()).isEqualTo(503);
	}

	private void expectDown(TestBrowser browser) {
		HttpResponse<String> health = inTime(() -> browser.get("/api/health"));
		assertThat(health.statusCode()).isEqualTo(503);
		assertThat(health.body()).contains("\"database\":{\"status\":\"DOWN\"}")
			.endsWith("\"status\":\"DOWN\"}")
			.doesNotContainIgnoringCase("exception")
			.doesNotContain("jdbc:");
	}

	private static HttpResponse<String> inTime(Supplier<HttpResponse<String>> call) {
		Instant start = Instant.now();
		HttpResponse<String> response = call.get();
		assertThat(Duration.between(start, Instant.now())).isLessThan(LIMIT);
		return response;
	}

}
