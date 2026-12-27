package com.policytrace.reconciliation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Broker only, see SecurityConfig. */
@Tag(name = "Comparison with Stripe")
@RestController
@RequestMapping("/api/reconciliation")
class ReconciliationController {

	@Schema(name = "ComparisonCheck")
	record Check(@NotNull(message = "Say PAYMENT or REFUND.") Comparison.Kind kind,
			@NotNull(message = "The id is missing.") Long id) {
	}

	private final Reconciliation reconciliation;

	ReconciliationController(Reconciliation reconciliation) {
		this.reconciliation = reconciliation;
	}

	@Operation(summary = "Every payment and refund next to what Stripe says about it at this moment (broker)")
	@GetMapping
	Comparison compare() {
		return reconciliation.compare();
	}

	@Operation(summary = "Ask Stripe about one payment or one part of a refund, and save the answer (broker)")
	@PostMapping("/check")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void check(@Valid @RequestBody Check request) {
		reconciliation.check(request.kind(), request.id());
	}

}
