package com.policytrace.cancellation;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.policytrace.pricing.CancelledBy;
import com.policytrace.web.PlainText;

/** Cancelling for real. The preview needs only the first two. */
record CancellationRequest(

		@NotNull(message = "Choose a date.")
		LocalDate cancelledOn,

		@NotNull(message = "Choose who asked to cancel.")
		CancelledBy cancelledBy,

		@NotNull(message = "The policy version is missing.")
		Long version,

		@NotBlank(message = "Enter a reason.")
		@Size(max = 500, message = "Use at most 500 characters.")
		@Pattern(regexp = PlainText.LINES, message = PlainText.MESSAGE)
		String reason) {

	record ForPreview(

			@NotNull(message = "Choose a date.")
			LocalDate cancelledOn,

			@NotNull(message = "Choose who asked to cancel.")
			CancelledBy cancelledBy) {
	}

	CancellationRequest {
		reason = reason == null ? null : reason.strip();
	}

}
