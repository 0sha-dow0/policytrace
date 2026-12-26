package com.policytrace.demo;

import static com.policytrace.IntegrationTest.BROKER_EMAIL;
import static com.policytrace.IntegrationTest.BROKER_PASSWORD;
import static com.policytrace.IntegrationTest.POLICYHOLDER_EMAIL;
import static com.policytrace.IntegrationTest.POLICYHOLDER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import com.policytrace.AppProperties;
import com.policytrace.IntegrationTest;
import com.policytrace.auth.Role;
import com.policytrace.auth.UserAccount;
import com.policytrace.auth.UserAccountRepository;
import com.policytrace.customer.CustomerRepository;

/** Runs the seeder again, as a restart does. Each test is rolled back. */
@IntegrationTest
@Transactional
class DemoUsersSeederTest {

	@Autowired
	UserAccountRepository users;

	@Autowired
	CustomerRepository customers;

	@Autowired
	PasswordEncoder encoder;

	@Test
	void passwordsAreStoredOnlyAsHashes() {
		assertThat(hashOf(BROKER_EMAIL)).startsWith("{bcrypt}").doesNotContain(BROKER_PASSWORD);
		assertThat(hashOf(POLICYHOLDER_EMAIL)).startsWith("{bcrypt}").doesNotContain(POLICYHOLDER_PASSWORD);
	}

	@Test
	void aRestartChangesNothing() {
		long usersBefore = users.count();
		long customersBefore = customers.count();
		String brokerHash = hashOf(BROKER_EMAIL);
		String holderHash = hashOf(POLICYHOLDER_EMAIL);

		restartWith(BROKER_PASSWORD, POLICYHOLDER_PASSWORD);

		assertThat(users.count()).isEqualTo(usersBefore);
		assertThat(customers.count()).isEqualTo(customersBefore);
		assertThat(hashOf(BROKER_EMAIL)).isEqualTo(brokerHash);
		assertThat(hashOf(POLICYHOLDER_EMAIL)).isEqualTo(holderHash);
	}

	@Test
	void aRestartAppliesAChangedPassword() {
		long usersBefore = users.count();

		restartWith("a-new-broker-password", POLICYHOLDER_PASSWORD);

		assertThat(encoder.matches("a-new-broker-password", hashOf(BROKER_EMAIL))).isTrue();
		assertThat(encoder.matches(BROKER_PASSWORD, hashOf(BROKER_EMAIL))).isFalse();
		assertThat(encoder.matches(POLICYHOLDER_PASSWORD, hashOf(POLICYHOLDER_EMAIL))).isTrue();
		assertThat(users.count()).isEqualTo(usersBefore);
	}

	/** Every policyholder logs in with the same demo password, also customers the broker created. */
	@Test
	void aRestartAppliesTheChangedPasswordToEveryPolicyholder() {
		long customer = customers.findAll().getFirst().getId();
		users.save(new UserAccount("another@maplestreet.example", encoder.encode(POLICYHOLDER_PASSWORD),
				Role.POLICYHOLDER, customer));

		restartWith(BROKER_PASSWORD, "a-new-holder-password");

		assertThat(encoder.matches("a-new-holder-password", hashOf(POLICYHOLDER_EMAIL))).isTrue();
		assertThat(encoder.matches("a-new-holder-password", hashOf("another@maplestreet.example"))).isTrue();
		assertThat(encoder.matches(BROKER_PASSWORD, hashOf(BROKER_EMAIL))).isTrue();
	}

	private void restartWith(String brokerPassword, String policyholderPassword) {
		AppProperties props = new AppProperties("http://localhost:5173", true,
				new AppProperties.Demo(true, brokerPassword, policyholderPassword), null, null);
		new DemoUsersSeeder(props, users, customers, encoder).run(null);
		users.flush();
	}

	private String hashOf(String email) {
		return users.findByEmail(email).orElseThrow().getPasswordHash();
	}

}
