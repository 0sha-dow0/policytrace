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

/**
 * Starts the whole app against a real Postgres, reachable through MockMvc and through real HTTP. Test classes
 * with only this annotation share one app and one database, which keeps the suite fast.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = { "DATABASE_URL=jdbc:postgresql://replaced-by-testcontainers/db",
		"DATABASE_USERNAME=unused", "DATABASE_PASSWORD=unused", "COOKIE_SECURE=true", "DEMO_MODE=true",
		"DEMO_BROKER_PASSWORD=" + IntegrationTest.BROKER_PASSWORD,
		"DEMO_POLICYHOLDER_PASSWORD=" + IntegrationTest.POLICYHOLDER_PASSWORD })
public @interface IntegrationTest {

	String BROKER_EMAIL = "broker@policytrace.example";

	String POLICYHOLDER_EMAIL = "owner@rosewoodbakery.example";

	String BROKER_PASSWORD = "broker-test-password";

	String POLICYHOLDER_PASSWORD = "holder-test-password";

}
