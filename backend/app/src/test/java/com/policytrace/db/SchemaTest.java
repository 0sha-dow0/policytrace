package com.policytrace.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.policytrace.IntegrationTest;

/** The database itself refuses bad rows, whatever the Java code does. */
@IntegrationTest
class SchemaTest {

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void flywayCreatedTheTablesInTheirOwnSchema() {
		assertThat(jdbc.queryForList("""
				select table_name from information_schema.tables
				where table_schema = 'policytrace' order by table_name
				""", String.class)).contains("customers", "users", "policies", "coverages",
				"coverage_versions", "policy_events", "ledger_entries", "payments", "payment_lines", "refunds",
				"refund_lines", "documents", "signatures", "integration_events", "idempotency_keys");
		assertThat(jdbc.queryForList("""
				select table_name from information_schema.tables where table_schema = 'public'
				""", String.class)).isEmpty();
	}

	/** No row disappears because another one was deleted, and every link can be looked up from both sides. */
	@Test
	void everyForeignKeyHasAnIndexAndNoneDeletesAlong() {
		assertThat(jdbc.queryForList("""
				select c.conname from pg_constraint c
				where c.contype = 'f' and c.connamespace = 'policytrace'::regnamespace
					and (c.confdeltype <> 'a' or c.confupdtype <> 'a' or not exists (
						select 1 from pg_index i where i.indrelid = c.conrelid and i.indkey[0] = c.conkey[1]))
				""", String.class)).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "a broker with a customer, new@x.example, BROKER, true, users_role_customer",
			"a policyholder without one, new@x.example, POLICYHOLDER, false, users_role_customer",
			"an unknown role, new@x.example, ADMIN, false, users_role",
			"an email with capitals, New@x.example, BROKER, false, users_email",
			"an email in use, broker@policytrace.example, BROKER, false, users_email" })
	void badUsersAreRefused(String what, String email, String role, boolean hasCustomer, String constraint) {
		Long customerId = hasCustomer ? jdbc.queryForObject("select min(id) from customers", Long.class) : null;

		assertThatThrownBy(() -> jdbc.update(
				"insert into users (email, password_hash, role, customer_id) values (?, 'x', ?, ?)", email, role,
				customerId))
			.as(what)
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining(constraint);
	}

	@Test
	void aUserOfAnUnknownCustomerIsRefused() {
		assertThatThrownBy(() -> jdbc.update("""
				insert into users (email, password_hash, role, customer_id)
				values ('new@x.example', 'x', 'POLICYHOLDER', 999999)
				""")).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("users_customer_id_fkey");
	}

	@ParameterizedTest
	@CsvSource({ "FARM, 100.00", "BAKERY, 0.00", "BAKERY, -1.00" })
	void badCustomersAreRefused(String type, String sales) {
		assertThatThrownBy(() -> jdbc.update("""
				insert into customers (business_name, business_type, annual_sales, contact_email)
				values ('Test', ?, ?::numeric, 'a@b.example')
				""", type, sales)).isInstanceOf(DataIntegrityViolationException.class);
	}

}
