package com.policytrace.demo;

import java.math.BigDecimal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.policytrace.AppProperties;
import com.policytrace.auth.Role;
import com.policytrace.auth.UserAccount;
import com.policytrace.auth.UserAccountRepository;
import com.policytrace.customer.BusinessType;
import com.policytrace.customer.Customer;
import com.policytrace.customer.CustomerRepository;

/**
 * Creates the demo logins at startup when demo mode is on. Passwords come from the environment and are
 * re-applied on each start, so changing them in the environment takes effect after a restart.
 */
@Component
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class DemoUsersSeeder implements ApplicationRunner {

	static final String BROKER_EMAIL = "broker@policytrace.example";

	static final String ROSEWOOD_EMAIL = "owner@rosewoodbakery.example";

	private static final Logger log = LoggerFactory.getLogger(DemoUsersSeeder.class);

	private final AppProperties.Demo demo;

	private final UserAccountRepository users;

	private final CustomerRepository customers;

	private final PasswordEncoder encoder;

	DemoUsersSeeder(AppProperties props, UserAccountRepository users, CustomerRepository customers,
			PasswordEncoder encoder) {
		this.demo = props.demo();
		this.users = users;
		this.customers = customers;
		this.encoder = encoder;
	}

	@Override
	@Transactional
	public void run(ApplicationArguments args) {
		if (!StringUtils.hasText(demo.brokerPassword()) || !StringUtils.hasText(demo.policyholderPassword())) {
			throw new IllegalStateException(
					"DEMO_MODE is on, so DEMO_BROKER_PASSWORD and DEMO_POLICYHOLDER_PASSWORD must be set.");
		}

		UserAccount broker = users.findByEmail(BROKER_EMAIL)
			.orElseGet(() -> new UserAccount(BROKER_EMAIL, "", Role.BROKER, null));
		applyPassword(broker, demo.brokerPassword());

		UserAccount rosewood = users.findByEmail(ROSEWOOD_EMAIL).orElseGet(() -> {
			Customer customer = customers.save(new Customer("Rosewood Bakery", BusinessType.BAKERY,
					new BigDecimal("500000.00"), ROSEWOOD_EMAIL));
			return new UserAccount(ROSEWOOD_EMAIL, "", Role.POLICYHOLDER, customer.getId());
		});
		applyPassword(rosewood, demo.policyholderPassword());

		log.info("Demo logins ready: {}, {}", BROKER_EMAIL, ROSEWOOD_EMAIL);
	}

	private void applyPassword(UserAccount account, String password) {
		if (account.getId() == null || !encoder.matches(password, account.getPasswordHash())) {
			account.setPasswordHash(encoder.encode(password));
			users.save(account);
		}
	}

}
