package com.policytrace.fake;

import org.springframework.boot.SpringApplication;

import com.policytrace.PolicyTraceApplication;
import com.policytrace.TestcontainersConfiguration;

/**
 * The whole app on port 8080 with an empty database, a fake Stripe and a fake DocuSign. For browser tests, and to
 * try the app without any account. Needs only Docker. Run in backend/:
 *
 * <pre>./mvnw -pl app -am spring-boot:test-run</pre>
 *
 * The logins are broker@policytrace.example and owner@rosewoodbakery.example. Their passwords come from
 * DEMO_BROKER_PASSWORD and DEMO_POLICYHOLDER_PASSWORD. Without those, they are "broker-demo" and "customer-demo".
 * APP_URL and PORT can be set too.
 */
public final class FakePolicyTrace {

	private FakePolicyTrace() {
	}

	public static void main(String[] args) {
		SpringApplication.from(PolicyTraceApplication::main)
			.with(TestcontainersConfiguration.class, FakeGateways.class, FakePages.class)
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

	private static String environment(String name, String otherwise) {
		String value = System.getenv(name);
		return value == null || value.isBlank() ? otherwise : value;
	}

}
