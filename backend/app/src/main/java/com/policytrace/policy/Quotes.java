package com.policytrace.policy;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.policytrace.BusinessClock;
import com.policytrace.customer.Customer;
import com.policytrace.customer.CustomerRepository;
import com.policytrace.pricing.AddOn;
import com.policytrace.web.ApiException;

/** Checks what the broker chose and prices it. */
@Component
class Quotes {

	private static final int MAX_DAYS_AHEAD = 90;

	private final CustomerRepository customers;

	private final BusinessClock clock;

	Quotes(CustomerRepository customers, BusinessClock clock) {
		this.customers = customers;
		this.clock = clock;
	}

	Quote price(NewPolicy request) {
		Customer customer = customers.findById(request.customerId())
			.orElseThrow(() -> ApiException.invalid("customerId", "This customer does not exist."));
		checkStartDate(request.startDate(), clock.today());
		checkAddOns(request.addOns());
		try {
			return Quote.of(customer, request.limit(), request.startDate(), request.addOns());
		}
		catch (IllegalArgumentException e) {
			throw ApiException.invalid("customerId", e.getMessage());
		}
	}

	/**
	 * A policy that started exactly one year ago ends today, so it is already over. That is why the earliest
	 * date is one day later. This also holds around Feb 29.
	 */
	static void checkStartDate(LocalDate startDate, LocalDate today) {
		LocalDate earliest = today.minusYears(1).plusDays(1);
		LocalDate latest = today.plusDays(MAX_DAYS_AHEAD);
		if (startDate.isBefore(earliest)) {
			throw ApiException.invalid("startDate",
					"The start date can be at most one year back. The earliest is " + earliest + ".");
		}
		if (startDate.isAfter(latest)) {
			throw ApiException.invalid("startDate", "The start date can be at most " + MAX_DAYS_AHEAD
					+ " days ahead. The latest is " + latest + ".");
		}
	}

	private static void checkAddOns(List<AddOn> addOns) {
		if (new HashSet<>(addOns).size() < addOns.size() || addOns.stream().anyMatch(Objects::isNull)) {
			throw ApiException.invalid("addOns", "Each add-on can be picked once.");
		}
	}

}
