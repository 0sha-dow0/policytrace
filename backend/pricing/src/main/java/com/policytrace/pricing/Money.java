package com.policytrace.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** The few rules that every amount shares: 2 decimals, one rounding, and how it is shown. */
final class Money {

	static final BigDecimal ZERO = new BigDecimal("0.00");

	/** Stripe takes no payment below this. */
	static final BigDecimal LOWEST_CARD_PAYMENT = new BigDecimal("0.50");

	private Money() {
	}

	/** The only rounding of money: one division, straight to cents, half up. */
	static BigDecimal roundToCents(BigDecimal product, BigDecimal divisor) {
		return product.divide(divisor, 2, RoundingMode.HALF_UP);
	}

	/** For display only. Rounding this value again could give a wrong cent. */
	static BigDecimal withTenDecimals(BigDecimal product, BigDecimal divisor) {
		return product.divide(divisor, 10, RoundingMode.HALF_UP);
	}

	/** Refuses saved numbers that do not add up, so an explanation can never disagree with its amount. */
	static void checkResult(BigDecimal product, BigDecimal divisor, BigDecimal unrounded, BigDecimal result) {
		if (!roundToCents(product, divisor).equals(result) || !withTenDecimals(product, divisor).equals(unrounded)) {
			throw new IllegalArgumentException("The result does not match the calculation.");
		}
	}

	/** Every record passes its amounts through here, so they always have 2 decimals and equals works. */
	static BigDecimal cents(BigDecimal amount, String name) {
		return decimals(amount, 2, name);
	}

	static BigDecimal notNegative(BigDecimal amount, String name) {
		BigDecimal cents = cents(amount, name);
		if (cents.signum() < 0) {
			throw new IllegalArgumentException(name + " cannot be negative.");
		}
		return cents;
	}

	static BigDecimal aboveZero(BigDecimal amount, String name) {
		if (required(amount, name).signum() <= 0) {
			throw new IllegalArgumentException(name + " must be above zero.");
		}
		return amount;
	}

	/** The same value with exactly this many decimals. Never rounds. */
	static BigDecimal decimals(BigDecimal value, int decimals, String name) {
		if (required(value, name).stripTrailingZeros().scale() > decimals) {
			throw new IllegalArgumentException(name + " can have at most " + decimals + " decimals.");
		}
		return value.setScale(decimals);
	}

	static <T> T required(T value, String name) {
		if (value == null) {
			throw new IllegalArgumentException(name + " is missing.");
		}
		return value;
	}

	/** Always like $1,825.00, whatever language the server runs in. */
	static String text(BigDecimal amount) {
		return String.format(Locale.US, "$%,.2f", amount);
	}

}
