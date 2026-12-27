package com.policytrace.policy;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.constraints.NotNull;

import com.policytrace.pricing.AddOn;
import com.policytrace.pricing.CoverageLimit;

/** What the broker chooses. The same for a price preview and for issuing. */
public record NewPolicy(

		@NotNull(message = "Choose a customer.")
		Long customerId,

		@NotNull(message = "Choose a limit.")
		CoverageLimit limit,

		@NotNull(message = "Choose a start date.")
		LocalDate startDate,

		List<AddOn> addOns) {

	public NewPolicy {
		addOns = addOns == null ? List.of() : addOns;
	}

}
