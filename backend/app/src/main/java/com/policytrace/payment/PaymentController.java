package com.policytrace.payment;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.auth.AppUser;
import com.policytrace.web.RequestKey;

@Tag(name = "Payments")
@RestController
@RequestMapping("/api")
class PaymentController {

	private final PaymentService payments;

	PaymentController(PaymentService payments) {
		this.payments = payments;
	}

	@Operation(summary = "Open the Stripe page to pay everything that is due (policyholder)")
	@PostMapping("/policies/{id}/payments")
	@ResponseStatus(HttpStatus.CREATED)
	PaymentService.Link pay(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key) {
		return payments.pay(user, id, new RequestKey(user.id(), key, "POST /api/policies/" + id + "/payments"));
	}

	@Operation(summary = "One payment. While it is under way, Stripe is asked first")
	@GetMapping("/payments/{id}")
	PaymentService.PaymentView payment(@AuthenticationPrincipal AppUser user, @PathVariable long id) {
		return payments.view(user, id);
	}

}
