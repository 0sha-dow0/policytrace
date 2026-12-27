package com.policytrace.payment.stripe;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.policytrace.IntegrationTest;
import com.policytrace.payment.PaymentGateway.PageRequest;

/** Java counts time in billionths of a second. The database rounds it to millionths. The key must not notice. */
@IntegrationTest
class StripePageKeyTest {

	@Autowired
	JdbcClient jdbc;

	@ParameterizedTest
	@ValueSource(strings = { "2026-12-26T18:00:00Z", "2026-12-26T18:00:00.123456Z", "2026-12-26T18:00:00.123456499Z",
			"2026-12-26T18:00:00.123456500Z", "2026-12-26T18:00:00.123456789Z", "2026-12-26T18:00:00.999999999Z" })
	void aPaymentReadBackFromTheDatabaseHasTheSameKey(Instant createdAt) {
		Instant readBack = jdbc.sql("select cast(? as timestamptz)")
			.param(createdAt.atOffset(ZoneOffset.UTC))
			.query(OffsetDateTime.class)
			.single()
			.toInstant();

		assertThat(key(readBack)).isEqualTo(key(createdAt));
	}

	private static String key(Instant createdAt) {
		return StripeGateway.pageKey(new PageRequest(7, createdAt, new BigDecimal("9125.00"), "Policy GL-100001",
				"owner@maplestreet.example", "http://localhost:5173/payments/7"));
	}

}
