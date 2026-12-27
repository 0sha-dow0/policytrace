package com.policytrace.customer;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.auth.AppUser;
import com.policytrace.pricing.BusinessType;
import com.policytrace.web.PlainText;
import com.policytrace.web.Reason;
import com.policytrace.web.RequestKey;

/** Broker only, see SecurityConfig. */
@Tag(name = "Customers")
@RestController
@RequestMapping("/api/customers")
class CustomerController {

	/**
	 * Stripe refuses an address such as owner@maple, so that customer could never pay. Empty is fine here, because
	 * it has its own message.
	 */
	private static final String EMAIL_WITH_A_DOT = "|.*@([^@.\\[\\]]+\\.)+[^@.\\[\\]]+";

	/** The most that DocuSign takes for the name and the email of a signer. */
	private static final int MAX_LENGTH = 100;

	private static final String TOO_LONG = "Use at most 100 characters.";

	/** Sales are text, so a value that is not an amount gets its own message. */
	record NewCustomer(

			@NotBlank(message = "Enter the business name.")
			@Size(max = MAX_LENGTH, message = TOO_LONG)
			@Pattern(regexp = PlainText.LINE, message = PlainText.MESSAGE)
			String businessName,

			@NotNull(message = "Choose a business type.")
			BusinessType businessType,

			@NotNull(message = "Enter the annual sales.")
			@Pattern(regexp = "\\d{1,10}(\\.\\d{1,2})?", message = "Enter an amount such as 500000.00.")
			String annualSales,

			@NotBlank(message = "Enter the contact email.")
			@Email(regexp = EMAIL_WITH_A_DOT, message = "Enter a valid email.")
			@Size(max = MAX_LENGTH, message = TOO_LONG)
			@Pattern(regexp = PlainText.LINE, message = PlainText.MESSAGE)
			String contactEmail) {

		NewCustomer {
			businessName = businessName == null ? null : businessName.strip();
			annualSales = annualSales == null ? null : annualSales.strip();
			// Logins are stored in lower case.
			contactEmail = contactEmail == null ? null : contactEmail.strip().toLowerCase(Locale.ROOT);
		}

		Customer toCustomer() {
			return new Customer(businessName, businessType, new BigDecimal(annualSales).setScale(2), contactEmail);
		}
	}

	record CorrectedCustomer(

			@NotBlank(message = "Enter the business name.")
			@Size(max = MAX_LENGTH, message = TOO_LONG)
			@Pattern(regexp = PlainText.LINE, message = PlainText.MESSAGE)
			String businessName,

			@NotBlank(message = "Enter the contact email.")
			@Email(regexp = EMAIL_WITH_A_DOT, message = "Enter a valid email.")
			@Size(max = MAX_LENGTH, message = TOO_LONG)
			@Pattern(regexp = PlainText.LINE, message = PlainText.MESSAGE)
			String contactEmail,

			@Reason
			String reason) {

		CorrectedCustomer {
			businessName = businessName == null ? null : businessName.strip();
			contactEmail = contactEmail == null ? null : contactEmail.strip().toLowerCase(Locale.ROOT);
			reason = reason == null ? null : reason.strip();
		}
	}

	record CustomerView(long id, String businessName, BusinessType businessType, BigDecimal annualSales,
			String contactEmail) {

		static CustomerView of(Customer customer) {
			return new CustomerView(customer.getId(), customer.getBusinessName(), customer.getBusinessType(),
					customer.getAnnualSales(), customer.getContactEmail());
		}
	}

	private final CustomerRepository customers;

	private final CustomerService service;

	private final CustomerCorrection correction;

	CustomerController(CustomerRepository customers, CustomerService service, CustomerCorrection correction) {
		this.customers = customers;
		this.service = service;
		this.correction = correction;
	}

	@Operation(summary = "All customers (broker)")
	@GetMapping
	List<CustomerView> all() {
		return customers.findAllByOrderByIdDesc().stream().map(CustomerView::of).toList();
	}

	@Operation(summary = "Create a customer and their login (broker)")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	CustomerView create(@Valid @RequestBody NewCustomer request) {
		return CustomerView.of(service.create(request.toCustomer()));
	}

	@Operation(summary = "Correct the name or the email of a customer (broker)")
	@PostMapping("/{id}/corrections")
	CustomerView correct(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody CorrectedCustomer request) {
		return correction.correct(user, id, request.businessName(), request.contactEmail(), request.reason(),
				new RequestKey(user.id(), key, "POST /api/customers/" + id + "/corrections"));
	}

}
