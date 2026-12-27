package com.policytrace.demo;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;

import com.policytrace.BusinessClock;
import com.policytrace.IntegrationTest;

/**
 * The whole app with the demo data, loaded at the start like on the live site. A reset removes everything, so these
 * tests have their own database. It is December 26, 2026 until a test goes to another day.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@IntegrationTest
@Import(DemoTest.Calendar.class)
@TestPropertySource(properties = "app.demo.load-at-start=true")
@interface DemoTest {

	@TestConfiguration(proxyBeanMethods = false)
	class Calendar {

		static final LocalDate TODAY = LocalDate.of(2026, 12, 26);

		private volatile Duration ahead;

		Calendar() {
			goTo(TODAY);
		}

		void goTo(LocalDate day) {
			// 10 in the morning in US Pacific.
			ahead = Duration.between(Instant.now(), day.atTime(18, 0).toInstant(ZoneOffset.UTC));
		}

		@Bean
		@Primary
		BusinessClock movableClock() {
			InstantSource time = () -> Instant.now().plus(ahead);
			return new BusinessClock(Clock.tick(time.withZone(ZoneOffset.UTC), Duration.ofNanos(1000)));
		}

	}

}
