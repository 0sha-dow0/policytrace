package com.policytrace.pricing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which payments a refund goes back to (SPEC 4.8). Stripe returns money payment by payment and never more than was
 * paid, so a card can take what was paid with it minus what already went back. Payments are in order, oldest first.
 */
public final class RefundPlan {

	/**
	 * A successful payment.
	 *
	 * @param card tells cards apart. It is only compared
	 * @param returned what already went back to it or is on its way
	 */
	public record Paid(long paymentId, String card, BigDecimal amount, BigDecimal returned) {

		public Paid {
			Money.required(card, "The card");
			amount = Money.notNegative(amount, "The paid amount");
			returned = Money.notNegative(returned, "The returned amount");
			if (returned.compareTo(amount) > 0) {
				throw new IllegalArgumentException("More went back than was paid.");
			}
		}

		/** What can still go back to this payment. */
		public BigDecimal left() {
			return amount.subtract(returned);
		}

	}

	/** What goes back to one payment. */
	public record Part(long paymentId, String card, BigDecimal amount) {
	}

	private RefundPlan() {
	}

	/** In the order the cards were first used. */
	public static Map<String, BigDecimal> canTake(List<Paid> payments) {
		Map<String, BigDecimal> cards = new LinkedHashMap<>();
		payments.forEach(payment -> cards.merge(payment.card(), payment.left(), BigDecimal::add));
		return cards;
	}

	/** @throws IllegalArgumentException when this card cannot take the whole amount */
	public static List<Part> toOneCard(List<Paid> payments, String card, BigDecimal amount) {
		return fill(payments, List.of(card), amount);
	}

	/** As much as possible to the card that can take most, then the next. */
	public static List<Part> split(List<Paid> payments, BigDecimal amount) {
		// The sort keeps the order of cards that can take the same.
		return fill(payments, canTake(payments).entrySet()
			.stream()
			.sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
			.map(Map.Entry::getKey)
			.toList(), amount);
	}

	private static List<Part> fill(List<Paid> payments, List<String> cards, BigDecimal amount) {
		BigDecimal rest = Money.aboveZero(Money.cents(amount, "The refund"), "The refund");
		List<Part> parts = new ArrayList<>();
		for (String card : cards) {
			for (Paid payment : payments) {
				BigDecimal part = rest.min(payment.left());
				if (payment.card().equals(card) && part.signum() > 0) {
					parts.add(new Part(payment.paymentId(), card, part));
					rest = rest.subtract(part);
				}
			}
		}
		if (rest.signum() > 0) {
			throw new IllegalArgumentException("The refund is more than can go back.");
		}
		return parts;
	}

}
