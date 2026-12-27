package com.policytrace.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** A change to a policy with a reason, based on the version the person was looking at. */
public record ReasonedChange(

		@NotNull(message = "The policy version is missing.")
		Long version,

		@NotBlank(message = "Enter a reason.")
		@Size(max = 500, message = "Use at most 500 characters.")
		@Pattern(regexp = PlainText.LINES, message = PlainText.MESSAGE)
		String reason) {

	public ReasonedChange {
		reason = reason == null ? null : reason.strip();
	}

}
