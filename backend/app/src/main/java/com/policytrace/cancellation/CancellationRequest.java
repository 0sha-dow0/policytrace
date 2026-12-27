package com.policytrace.cancellation;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;

import com.policytrace.pricing.CancelledBy;
import com.policytrace.web.Reason;

/** Cancelling for real. The preview needs only the first two. */
public record CancellationRequest(

		@NotNull(message = "Choose a date.")
		LocalDate cancelledOn,

		@NotNull(message = "Choose who asked to cancel.")
		CancelledBy cancelledBy,

		@NotNull(message = "The policy version is missing.")
		Long version,

		@Reason
		String reason) {

	record ForPreview(

			@NotNull(message = "Choose a date.")
			LocalDate cancelledOn,

			@NotNull(message = "Choose who asked to cancel.")
			CancelledBy cancelledBy) {
	}

	public CancellationRequest {
		reason = reason == null ? null : reason.strip();
	}

}
