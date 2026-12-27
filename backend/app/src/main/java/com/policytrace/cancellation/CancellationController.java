package com.policytrace.cancellation;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.policytrace.auth.AppUser;
import com.policytrace.policy.PolicyPage;
import com.policytrace.web.RequestKey;

/** Only for the broker. See SecurityConfig. */
@Tag(name = "Cancellation")
@RestController
@RequestMapping("/api/policies/{id}/cancellation")
class CancellationController {

	private final PolicyCancellation cancellation;

	CancellationController(PolicyCancellation cancellation) {
		this.cancellation = cancellation;
	}

	@Operation(summary = "What would go back to the customer (broker)")
	@PostMapping("/preview")
	CancellationPreview preview(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@Valid @RequestBody CancellationRequest.ForPreview request) {
		return cancellation.preview(user, id, request.cancelledOn(), request.cancelledBy());
	}

	@Operation(summary = "Cancel an active policy, with a credit for the unused days (broker)")
	@PostMapping
	PolicyPage cancel(@AuthenticationPrincipal AppUser user, @PathVariable long id,
			@RequestHeader(name = RequestKey.HEADER, required = false) String key,
			@Valid @RequestBody CancellationRequest request) {
		return cancellation.cancel(user, id, request,
				new RequestKey(user.id(), key, "POST /api/policies/" + id + "/cancellation"));
	}

}
