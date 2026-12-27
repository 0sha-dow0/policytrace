package com.policytrace;

import java.math.BigDecimal;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.policytrace.auth.Role;
import com.policytrace.auth.UserAccount;
import com.policytrace.auth.UserAccountRepository;
import com.policytrace.customer.Customer;
import com.policytrace.customer.CustomerRepository;
import com.policytrace.pricing.BusinessType;

/** A customer without a policy, for tests that only need someone who can log in. */
@TestConfiguration(proxyBeanMethods = false)
public class RosewoodLogin {

	@Bean
	ApplicationRunner rosewood(CustomerRepository customers, UserAccountRepository users, PasswordEncoder encoder) {
		return args -> {
			String email = IntegrationTest.POLICYHOLDER_EMAIL;
			Customer customer = customers
				.save(new Customer("Rosewood Bakery", BusinessType.BAKERY, new BigDecimal("500000.00"), email));
			users.save(new UserAccount(email, encoder.encode(IntegrationTest.POLICYHOLDER_PASSWORD), Role.POLICYHOLDER,
					customer.getId()));
		};
	}

}
