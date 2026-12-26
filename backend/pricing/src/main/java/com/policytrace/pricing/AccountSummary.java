package com.policytrace.pricing;

import java.math.BigDecimal;
import java.util.List;

/** What a policy owes right now (SPEC 4.2 and 4.3). */
public record AccountSummary(BigDecimal balance, BigDecimal open, BigDecimal inProgress) {

	public enum LineState {

		/** Not linked to a payment or refund that succeeded or is under way. */
		OPEN,
		/** Reserved by a payment or refund that is under way. */
		IN_PROGRESS,
		/** Settled by a payment or refund that succeeded. */
		SETTLED

	}

	public record Line(BigDecimal amount, LineState state) {
	}

	/**
	 * Balance is calculated from the entries and the money moved. Open and in progress are calculated from the
	 * state of the lines. They must agree: balance = open + in progress.
	 */
	public static AccountSummary of(List<Line> lines, BigDecimal paid, BigDecimal refunded) {
		throw new UnsupportedOperationException("Milestone 2");
	}

	/** The open total when the customer owes, otherwise zero. */
	public BigDecimal amountDue() {
		throw new UnsupportedOperationException("Milestone 2");
	}

	/** The open total when the customer has a credit, as a positive number, otherwise zero. */
	public BigDecimal credit() {
		throw new UnsupportedOperationException("Milestone 2");
	}

}
