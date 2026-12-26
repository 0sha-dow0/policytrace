package com.policytrace;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/** Shared setup for tests that start the app against a real Postgres. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = { "DATABASE_URL=jdbc:postgresql://replaced-by-testcontainers/db",
		"DATABASE_USERNAME=unused", "DATABASE_PASSWORD=unused", "app.demo.enabled=true",
		"app.demo.broker-password=" + IntegrationTest.BROKER_PASSWORD,
		"app.demo.policyholder-password=" + IntegrationTest.POLICYHOLDER_PASSWORD })
public @interface IntegrationTest {

	String BROKER_EMAIL = "broker@policytrace.example";

	String POLICYHOLDER_EMAIL = "owner@rosewoodbakery.example";

	String BROKER_PASSWORD = "broker-test-password";

	String POLICYHOLDER_PASSWORD = "holder-test-password";

}
