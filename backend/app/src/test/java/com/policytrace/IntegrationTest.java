package com.policytrace;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import com.policytrace.fake.FakeGateways;

/**
 * Starts the whole app against a real Postgres, with a fake Stripe and DocuSign, reachable through MockMvc and
 * through real HTTP. Test classes with only this annotation share one app and one database, which keeps the suite
 * fast. The demo data is not loaded, only one customer who can log in.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, FakeGateways.class, RosewoodLogin.class })
@TestPropertySource(properties = { "DATABASE_URL=jdbc:postgresql://replaced-by-testcontainers/db",
		"DATABASE_USERNAME=unused", "DATABASE_PASSWORD=unused", "COOKIE_SECURE=true", "DEMO_MODE=true",
		"app.demo.load-at-start=false",
		"DEMO_BROKER_PASSWORD=" + IntegrationTest.BROKER_PASSWORD,
		"DEMO_POLICYHOLDER_PASSWORD=" + IntegrationTest.POLICYHOLDER_PASSWORD, "APP_URL=http://localhost:5173",
		"STRIPE_SECRET_KEY=sk_test_made-up", "STRIPE_WEBHOOK_SECRET=made-up", "DOCUSIGN_INTEGRATION_KEY=made-up",
		"DOCUSIGN_USER_ID=made-up", "DOCUSIGN_ACCOUNT_ID=made-up", "DOCUSIGN_PRIVATE_KEY_BASE64=bWFkZS11cA==" })
public @interface IntegrationTest {

	String BROKER_EMAIL = "broker@policytrace.example";

	String POLICYHOLDER_EMAIL = "owner@rosewoodbakery.example";

	String BROKER_PASSWORD = "broker-test-password";

	String POLICYHOLDER_PASSWORD = "holder-test-password";

}
