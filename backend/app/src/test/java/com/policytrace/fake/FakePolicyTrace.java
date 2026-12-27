package com.policytrace.fake;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.locks.LockSupport;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.filter.OncePerRequestFilter;

import com.policytrace.PolicyTraceApplication;
import com.policytrace.TestcontainersConfiguration;

/**
 * The whole app on port 8080 with its own database, a fake Stripe and a fake DocuSign. It loads the same demo data as
 * the live site, paid at the fake Stripe. For browser tests, and to try the app without any account. Needs only
 * Docker. Run in backend/:
 *
 * <pre>./mvnw -pl app -am spring-boot:test-run</pre>
 *
 * The logins are broker@policytrace.example and, for example, owner@rosewoodbakery.example. Their passwords come from
 * DEMO_BROKER_PASSWORD and DEMO_POLICYHOLDER_PASSWORD. Without those, they are "broker-demo" and "customer-demo".
 * APP_URL and PORT can be set too.
 */
public final class FakePolicyTrace {

	private FakePolicyTrace() {
	}

	public static void main(String[] args) {
		SpringApplication.from(PolicyTraceApplication::main)
			.with(TestcontainersConfiguration.class, FakeGateways.class, FakePages.class, WaitForDemoData.class)
			.run(
					// Arguments win over the environment, so real keys are never used here, even when they are set.
					"--DATABASE_URL=jdbc:postgresql://replaced-by-testcontainers/db", "--DATABASE_USERNAME=unused",
					"--DATABASE_PASSWORD=unused", "--STRIPE_SECRET_KEY=sk_test_fake",
					"--STRIPE_WEBHOOK_SECRET=fake", "--DOCUSIGN_INTEGRATION_KEY=fake", "--DOCUSIGN_USER_ID=fake",
					"--DOCUSIGN_ACCOUNT_ID=fake", "--DOCUSIGN_PRIVATE_KEY_BASE64=ZmFrZQ==", "--DEMO_MODE=true",
					// The local address has no https.
					"--COOKIE_SECURE=false", "--APP_URL=" + environment("APP_URL", "http://localhost:5173"),
					"--DEMO_BROKER_PASSWORD=" + environment("DEMO_BROKER_PASSWORD", "broker-demo"),
					"--DEMO_POLICYHOLDER_PASSWORD=" + environment("DEMO_POLICYHOLDER_PASSWORD", "customer-demo"));
	}

	/** Browser tests start as soon as the app answers. So the first answer waits until the demo data is there. */
	@TestConfiguration(proxyBeanMethods = false)
	static class WaitForDemoData {

		@Bean
		@Order(Ordered.HIGHEST_PRECEDENCE)
		OncePerRequestFilter waitForDemoData(JdbcClient jdbc) {
			return new OncePerRequestFilter() {

				private volatile boolean loaded;

				@Override
				protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
						FilterChain chain) throws ServletException, IOException {
					Instant giveUp = Instant.now().plusSeconds(60);
					while (!loaded && Instant.now().isBefore(giveUp)) {
						loaded = jdbc.sql("select exists (select 1 from policies)").query(Boolean.class).single();
						LockSupport.parkNanos(Duration.ofMillis(loaded ? 0 : 100).toNanos());
					}
					loaded = true;
					chain.doFilter(request, response);
				}

			};
		}

	}

	private static String environment(String name, String otherwise) {
		String value = System.getenv(name);
		return value == null || value.isBlank() ? otherwise : value;
	}

}
