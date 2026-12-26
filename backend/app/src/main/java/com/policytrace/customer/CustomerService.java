package com.policytrace.customer;

import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import com.policytrace.AppProperties;
import com.policytrace.auth.Role;
import com.policytrace.auth.UserAccount;
import com.policytrace.auth.UserAccountRepository;
import com.policytrace.pricing.BasePremium;
import com.policytrace.pricing.CoverageLimit;
import com.policytrace.web.ApiException;

@Service
class CustomerService {

	private final CustomerRepository customers;

	private final UserAccountRepository users;

	private final PasswordEncoder encoder;

	private final String demoPassword;

	private final TransactionTemplate transaction;

	CustomerService(CustomerRepository customers, UserAccountRepository users, PasswordEncoder encoder,
			AppProperties props, TransactionTemplate transaction) {
		this.customers = customers;
		this.users = users;
		this.encoder = encoder;
		this.demoPassword = props.demo().policyholderPassword();
		this.transaction = transaction;
	}

	/** Creates the customer and their login. Every policyholder has the same demo password, a simplification. */
	Customer create(Customer customer) {
		checkCanBePriced(customer);
		if (!StringUtils.hasText(demoPassword)) {
			throw ApiException.notPossibleNow("New customers need the demo password, which is not set on this server.");
		}
		if (users.findByEmail(customer.getContactEmail()).isPresent()) {
			throw emailTaken();
		}
		// Slow on purpose, so it stays outside the transaction.
		String passwordHash = encoder.encode(demoPassword);
		try {
			return transaction.execute(status -> {
				Customer saved = customers.save(customer);
				users.save(new UserAccount(saved.getContactEmail(), passwordHash, Role.POLICYHOLDER, saved.getId()));
				return saved;
			});
		}
		catch (DataIntegrityViolationException e) {
			// Someone else used the email in the meantime.
			if (users.findByEmail(customer.getContactEmail()).isPresent()) {
				throw emailTaken();
			}
			throw e;
		}
	}

	/** The higher limit gives the higher price. If even that one is too low, no policy is possible. */
	private static void checkCanBePriced(Customer customer) {
		try {
			BasePremium.of(customer.getAnnualSales(), customer.getBusinessType(), CoverageLimit.TWO_MILLION);
		}
		catch (IllegalArgumentException e) {
			throw ApiException.invalid("annualSales", e.getMessage());
		}
	}

	private static ApiException emailTaken() {
		return new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "This email already has a login.",
				Map.of("contactEmail", "This email already has a login."));
	}

}
