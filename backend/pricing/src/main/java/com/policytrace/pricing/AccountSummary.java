package com.policytrace.pricing;

import java.math.BigDecimal;
import java.util.List;

/** What a policy owes right now (SPEC 4.2 and 4.3). */
public record AccountSummary(BigDecimal balance, BigDecimal open, BigDecimal inProgress) {

	public AccountSummary {
		balance = Money.cents(balance, "The balance");
		open = Money.cents(open, "The open total");
		inProgress = Money.cents(inProgress, "The total in progress");
		// A difference means a line or a payment is missing. Better no number than a wrong one.
		if (!balance.equals(open.add(inProgress))) {
			throw new IllegalArgumentException(
					"The balance does not match the open lines and the lines in progress.");
		}
	}

	public enum LineState {

		/** Not linked to a payment or refund that succeeded or is under way. */
		OPEN,
		/** Reserved by a payment or refund that is under way. */
		IN_PROGRESS,
		/** Settled by a payment or refund that succeeded. */
		SETTLED

	}

	public record Line(BigDecimal amount, LineState state) {

		public Line {
			amount = Money.cents(amount, "The line amount");
			Money.required(state, "The line state");
		}

	}

	/**
	 * Balance is calculated from the entries and the money moved. Open and in progress are calculated from the
	 * state of the lines. They must agree: balance = open + in progress.
	 */
	public static AccountSummary of(List<Line> lines, BigDecimal paid, BigDecimal refunded) {
		BigDecimal entries = Money.ZERO;
		BigDecimal open = Money.ZERO;
		BigDecimal inProgress = Money.ZERO;
		for (Line line : Money.required(lines, "The list of lines")) {
			entries = entries.add(line.amount());
			if (line.state() == LineState.OPEN) {
				open = open.add(line.amount());
			}
			if (line.state() == LineState.IN_PROGRESS) {
				inProgress = inProgress.add(line.amount());
			}
		}
		BigDecimal balance = entries.subtract(Money.notNegative(paid, "The paid total"))
			.add(Money.notNegative(refunded, "The refunded total"));
		return new AccountSummary(balance, open, inProgress);
	}

	/** The open total when the customer owes, otherwise zero. */
	public BigDecimal amountDue() {
		return open.max(Money.ZERO);
	}

	/** Everything that is not paid yet, also what a payment under way will settle. Never below zero. */
	public BigDecimal unpaid() {
		return balance.max(Money.ZERO);
	}

	/** The open total when the customer has a credit, as a positive number, otherwise zero. */
	public BigDecimal credit() {
		return open.negate().max(Money.ZERO);
	}

	/** Everything that goes back to the customer, also what a refund under way will settle. Never below zero. */
	public BigDecimal owedBack() {
		return balance.negate().max(Money.ZERO);
	}

	/** True when something is due, but less than a card payment can be. It waits for the next payment. */
	public boolean tooSmallToPay() {
		return amountDue().signum() > 0 && amountDue().compareTo(Money.LOWEST_CARD_PAYMENT) < 0;
	}

}
