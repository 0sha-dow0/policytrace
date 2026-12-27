package com.policytrace;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import com.policytrace.policy.RecordingSettlement;

/**
 * The whole app, on July 6, 2026. So tests can use the dates and amounts of SPEC, whatever day it really is. Time
 * goes on from there, so entries keep their order. The settlement of cancelled policies and refunds is replaced by
 * one that only writes down when it was called.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@IntegrationTest
@Import({ InJuly2026.July.class, RecordingSettlement.class })
public @interface InJuly2026 {

	@TestConfiguration(proxyBeanMethods = false)
	class July {

		@Bean
		@Primary
		BusinessClock july() {
			return new BusinessClock(Clock.offset(Clock.systemUTC(),
					Duration.between(Instant.now(), Instant.parse("2026-07-06T17:00:00Z"))));
		}

	}

}
