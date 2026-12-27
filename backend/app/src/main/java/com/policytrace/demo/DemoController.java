package com.policytrace.demo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Broker only, see SecurityConfig. Outside demo mode this does not exist, so the answer is 404. */
@Tag(name = "Demo")
@RestController
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
class DemoController {

	private final DemoData data;

	DemoController(DemoData data) {
		this.data = data;
	}

	@Operation(summary = "Delete everything and load the demo data again (broker, demo mode only)")
	@PostMapping("/api/demo/reset")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void reset() {
		data.reset();
	}

}
