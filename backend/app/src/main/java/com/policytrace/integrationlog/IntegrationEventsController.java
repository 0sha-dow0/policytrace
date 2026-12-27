package com.policytrace.integrationlog;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Broker only, see SecurityConfig. */
@Tag(name = "Integration log")
@RestController
class IntegrationEventsController {

	private final IntegrationEvents events;

	IntegrationEventsController(IntegrationEvents events) {
		this.events = events;
	}

	@Operation(summary = "What we asked Stripe and DocuSign and what they told us, 50 at a time, newest first (broker)")
	@GetMapping("/api/integration-events")
	IntegrationEvents.Page events(@RequestParam(required = false) Long before) {
		return events.page(before == null ? Long.MAX_VALUE : before);
	}

}
