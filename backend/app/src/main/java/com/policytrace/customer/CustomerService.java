package com.policytrace.customer;

import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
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
public class CustomerService {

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
		String passwordHash = hashDemoPassword();
		try {
			return transaction.execute(status -> {
				save(customer, passwordHash);
				return customer;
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

	/** Slow on purpose, so it stays outside any transaction. */
	public String hashDemoPassword() {
		return encoder.encode(demoPassword);
	}

	/** @return the login of the new customer */
	@Transactional(propagation = Propagation.MANDATORY)
	public UserAccount save(Customer customer, String passwordHash) {
		customers.save(customer);
		return users.save(new UserAccount(customer.getContactEmail(), passwordHash, Role.POLICYHOLDER, customer.getId()));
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

	static ApiException emailTaken() {
		return new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "This email already has a login.",
				Map.of("contactEmail", "This email already has a login."));
	}

}
